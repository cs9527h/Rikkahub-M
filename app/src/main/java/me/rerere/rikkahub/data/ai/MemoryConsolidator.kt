package me.rerere.rikkahub.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import me.rerere.ai.agent.AgentEvent
import me.rerere.ai.agent.AgentFinishReason
import me.rerere.ai.agent.AgentHooks
import me.rerere.ai.agent.AgentRequest
import me.rerere.ai.agent.StepRequest
import me.rerere.ai.agent.runAgent
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.ui.UIMessage
import me.rerere.common.android.Logging
import me.rerere.common.util.formatExceptionForLog
import me.rerere.common.util.runCatchingCancellable
import me.rerere.rikkahub.data.ai.prompts.MemoryConsolidationConversation
import me.rerere.rikkahub.data.ai.prompts.buildMemoryConsolidationInput
import me.rerere.rikkahub.data.ai.prompts.buildMemoryConsolidationPrompt
import me.rerere.rikkahub.data.ai.tools.MemoryToolNames
import me.rerere.rikkahub.data.ai.memory.MemoryScopes
import me.rerere.rikkahub.data.ai.memory.MemoryValueGate
import me.rerere.rikkahub.data.ai.tools.buildMemoryTools
import me.rerere.rikkahub.data.ai.tools.createMemoryConversationTools
import me.rerere.rikkahub.data.ai.tools.dialogueMessages
import me.rerere.rikkahub.data.ai.tools.memoryWritePath
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.findProvider
import me.rerere.rikkahub.data.datastore.getAssistantById
import me.rerere.rikkahub.data.db.dao.MemoryConsolidationDAO
import me.rerere.rikkahub.data.db.dao.WorkspaceDAO
import me.rerere.rikkahub.data.db.entity.MemoryConsolidationEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.ConversationConfig
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.model.getChatModelOf
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.memoryId
import me.rerere.rikkahub.utils.JsonInstant
import kotlin.uuid.Uuid

private const val TAG = "MemoryConsolidator"

private const val MAX_STEPS = 32
private const val MAX_CONVERSATIONS_PER_RUN = 8

// 找待整理的对话时最多读这么多个候选：每个都要把消息读出来，刚开启记忆时候选可能有几百个
private const val MAX_SCANNED_CONVERSATIONS = 50
private const val MAX_TURNS_PER_CONVERSATION = 12
private const val MAX_TRANSCRIPT_LENGTH = 60_000
private const val RECENT_CONTEXT_MESSAGES = 6
private const val RECENT_CONTEXT_MESSAGE_LENGTH = 500
private const val USER_MESSAGE_LENGTH = 8000
private const val ASSISTANT_MESSAGE_LENGTH = 2000

// 更早的对话不再补整理：刚开启记忆或导入了一批旧对话时，不该把整段历史都交给模型
private const val PENDING_WINDOW_MS = 7L * 24 * 60 * 60 * 1000

/**
 * 后台记忆整理：把各个对话里上次整理之后新增的轮次交给一个只带记忆工具和对话查询工具的 agent，
 * 由它决定哪些事实值得长期保存。
 *
 * 主对话默认不写记忆，只在用户明确要求时才写；日常的积累都靠这里。
 * 什么时候整理由 [MemoryConsolidationScheduler] 决定。
 */
class MemoryConsolidator(
    private val providerManager: ProviderManager,
    private val usageRecorder: UsageRecorder,
    private val memoryRepository: MemoryRepository,
    private val conversationRepo: ConversationRepository,
    private val consolidationDao: MemoryConsolidationDAO,
    private val settingsStore: SettingsStore,
    private val workspaceDao: WorkspaceDAO,
) : MemoryConsolidationWorker {

    override suspend fun pendingOf(conversation: Conversation): PendingMemoryConversation? =
        withContext(Dispatchers.IO) {
            val assistant = settingsStore.awaitLoaded().getAssistantById(conversation.assistantId)
                ?: return@withContext null
            pendingOf(conversation, assistant)
        }

    private suspend fun workspaceIsLive(id: Uuid): Boolean = workspaceDao.getById(id.toString()) != null

    private suspend fun liveScope(assistant: Assistant, config: ConversationConfig?): String? =
        consolidationMemoryScope(assistant, config, ::workspaceIsLive)

    private suspend fun sourceScope(
        assistant: Assistant,
        serializedConfig: String,
        workspaceExists: suspend (Uuid) -> Boolean = ::workspaceIsLive,
    ): String? {
        // 持久化契约：空字符串表示未固定；JSON 内的空 workspaceId 表示明确没有项目。
        // 旧导入中若出现字面 null 或不可解码的固定配置，拒绝此条，不把它误当成助手默认项目。
        val pinned = if (serializedConfig.isEmpty()) null else {
            runCatching { JsonInstant.decodeFromString<ConversationConfig>(serializedConfig) }.getOrNull()
                ?: return null
        }
        return consolidationMemoryScope(assistant, pinned, workspaceExists)
    }

    // 缓存只用于选择候选；加载正文、请求以及工具执行时仍重新校验实时权限。
    private fun workspaceScan(): suspend (Uuid) -> Boolean {
        val observed = mutableMapOf<Uuid, Boolean>()
        return { id -> observed.getOrPut(id) { workspaceIsLive(id) } }
    }

    private suspend fun pendingOf(
        conversation: Conversation,
        assistant: Assistant,
        expectedScope: String? = null,
    ): PendingMemoryConversation? {
        val scope = liveScope(assistant, conversation.config) ?: return null
        if (expectedScope != null && scope != expectedScope) return null
        val pending = loadPendingTurns(conversation)
        return PendingMemoryConversation(
            conversationId = conversation.id,
            memoryId = scope,
            turns = pending.totalTurns,
            automatic = assistant.autoConsolidateMemory,
        ).takeIf { pending.turns.isNotEmpty() }
    }

    override suspend fun memoryIdsWithUpdates(): List<String> = withContext(Dispatchers.IO) {
        val assistants = settingsStore.awaitLoaded().assistants.filter { it.enableMemory }.associateBy { it.id.toString() }
        if (assistants.isEmpty()) return@withContext emptyList()
        val updated = consolidationDao.getUpdatedScopes(
            assistantIds = assistants.keys.toList(),
            since = System.currentTimeMillis() - PENDING_WINDOW_MS,
        )
        val scanWorkspace = workspaceScan()
        updated.mapNotNull { row ->
            val assistant = assistants[row.assistantId] ?: return@mapNotNull null
            sourceScope(assistant, row.config, scanWorkspace)
        }.distinct()
    }

    override suspend fun findPending(memoryId: String): List<PendingMemoryConversation> =
        withContext(Dispatchers.IO) {
            val assistants = settingsStore.awaitLoaded().consolidationAssistants(memoryId)
            // 自动与手动组分开限制，不能让另一组抢掉待处理名额。
            assistants.partition { it.autoConsolidateMemory }.toList()
                .filter { it.isNotEmpty() }
                .flatMap { group -> findPendingOf(memoryId, group.associateBy { it.id.toString() }) }
        }

    private suspend fun findPendingOf(
        memoryId: String,
        assistants: Map<String, Assistant>,
    ): List<PendingMemoryConversation> {
        val since = System.currentTimeMillis() - PENDING_WINDOW_MS
        var beforeUpdateAt = Long.MAX_VALUE
        var beforeId = ""
        val candidates = mutableListOf<Uuid>()
        val scanWorkspace = workspaceScan()
        // 外部项目的元数据不计入加载聊天正文的上限。用键集分页保持内存与聊天历史大小无关。
        while (candidates.size < MAX_SCANNED_CONVERSATIONS) {
            val rows = consolidationDao.getUpdatedSources(
                assistants.keys.toList(), since, MAX_SCANNED_CONVERSATIONS, beforeUpdateAt, beforeId,
            )
            if (rows.isEmpty()) break
            for (row in rows) {
                val assistant = assistants[row.assistantId] ?: continue
                if (sourceScope(assistant, row.config, scanWorkspace) == memoryId) {
                    candidates += Uuid.parse(row.id)
                    if (candidates.size >= MAX_SCANNED_CONVERSATIONS) break
                }
            }
            if (rows.size < MAX_SCANNED_CONVERSATIONS) break
            beforeUpdateAt = rows.last().updateAt
            beforeId = rows.last().id
        }
        return collectPending(candidates, limit = MAX_CONVERSATIONS_PER_RUN) { id ->
            val conversation = conversationRepo.getConversationById(id) ?: return@collectPending null
            val assistant = assistants[conversation.assistantId.toString()] ?: return@collectPending null
            pendingOf(conversation, assistant, expectedScope = memoryId)
        }
    }

    override suspend fun markConsolidated(conversation: Conversation) {
        withContext(Dispatchers.IO) {
            advance(conversation.id, maxOf(System.currentTimeMillis(), conversation.updateAt.toEpochMilli()))
        }
    }

    override suspend fun consolidate(
        memoryId: String,
        conversationIds: Set<Uuid>,
        fullReview: Boolean,
    ): MemoryConsolidationRun? = withContext(Dispatchers.IO) {
        try {
            consolidateStore(memoryId, conversationIds, fullReview)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logging.log(TAG, formatExceptionForLog("memory.consolidate", e))
            throw e
        }
    }

    private suspend fun consolidateStore(
        memoryId: String,
        conversationIds: Set<Uuid>,
        fullReview: Boolean,
    ): MemoryConsolidationRun? {
        val settings = settingsStore.awaitLoaded()
        val assistants = settings.consolidationAssistants(memoryId)
        if (assistants.isEmpty()) return null
        val assistantIds = assistants.map { it.id }.toSet()
        val assistantsById = assistants.associateBy { it.id }
        val projectId = memoryId.takeIf { it.startsWith(MemoryScopes.PROJECT_PREFIX) }
            ?.removePrefix(MemoryScopes.PROJECT_PREFIX)
        suspend fun isProjectLive(): Boolean = projectId == null || workspaceDao.getById(projectId) != null
        if (!isProjectLive()) return null

        suspend fun canReadConversation(id: Uuid): Boolean {
            val row = consolidationDao.getSource(id.toString()) ?: return false
            val assistant = settingsStore.awaitLoaded().getAssistantById(Uuid.parse(row.assistantId))
                ?.takeIf { it.id in assistantIds } ?: return false
            return sourceScope(assistant, row.config) == memoryId
        }

        val batches = conversationIds
            .filter { canReadConversation(it) }
            .mapNotNull { conversationRepo.getConversationById(it) }
            .filter { conversation ->
                val assistant = assistantsById[conversation.assistantId] ?: return@filter false
                liveScope(assistant, conversation.config) == memoryId
            }
            .sortedByDescending { it.updateAt }
            .mapNotNull { conversation ->
                val pending = loadPendingTurns(conversation)
                if (pending.turns.isEmpty()) null else Batch(conversation, pending)
            }
            .withinTranscriptBudget()
        if (!isProjectLive()) return null
        // 无合格对话时，仍允许现有设置绑定的主库做手动复查，但不凭任意 project:<id> 放开其它项目。
        if (batches.isEmpty() && assistants.none { it.memoryId == memoryId }) return null
        val files = memoryRepository.getFiles(memoryId).filterNot { it.isOutdated }
        // 没有新的轮次时，只有手动清理且记忆库里有东西才值得调用模型
        if (batches.isEmpty() && (!fullReview || files.isEmpty())) return null

        val (model, reasoningLevel) = settings.consolidationModel(
            batches.firstOrNull()?.conversation,
            batches.firstOrNull()?.conversation?.let { assistantsById[it.assistantId] }
                ?: assistants.first { it.memoryId == memoryId }
        )
            ?: error("No model available")
        val providerSetting = model.findProvider(settings.providers) ?: error("Provider not found")
        // 自动整理只增改；删文件只在用户手动要求清理整个记忆库时才允许
        // RM-032：后台整理是自动写记忆的主路径，写入前先过本地「值不值得记」判定，
        // 别让「帮我查一下」「谢谢」这类噪声落库后被每轮召回带上。
        val conversationContext = batches.mapTo(mutableSetOf()) { it.conversation.id }
        suspend fun ensureRunScope() {
            val reviewStillAllowed = if (batches.isNotEmpty()) true else {
                settingsStore.awaitLoaded().consolidationAssistants(memoryId).any {
                    it.id in assistantIds && it.memoryId == memoryId
                }
            }
            check(isProjectLive() && reviewStillAllowed && conversationContext.all { canReadConversation(it) }) {
                "Memory consolidation scope changed"
            }
        }
        val tools = (
            buildMemoryTools(memoryRepository, memoryId, valueGate = MemoryValueGate)
                .filter { fullReview || it.name != MemoryToolNames.DELETE } +
                createMemoryConversationTools(conversationRepo, assistantIds) { id ->
                    canReadConversation(id).also { if (it) conversationContext.add(id) }
                }
            ).map { tool ->
            tool.copy(execute = { args ->
                // 权限可能在 provider 生成工具调用期间改变，不能只在发送前校验。
                ensureRunScope()
                tool.execute(args)
            })
        }
        val systemPrompt = buildMemoryConsolidationPrompt(fullReview)
        // 整次整理的每一步用同一个会话 ID，服务端才能命中前面几步的缓存
        val params = backgroundTextGenerationParams(model, Uuid.random(), reasoningLevel)
        val hooks = object : AgentHooks {
            override suspend fun prepareStep(messages: List<UIMessage>): StepRequest {
                ensureRunScope()
                val system = (listOf(systemPrompt) + tools.map { it.systemPrompt(model, messages) })
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
                return StepRequest(messages = listOf(UIMessage.system(system)) + messages, params = params)
            }
        }

        val finished = runAgent(
            request = AgentRequest(
                provider = usageRecorder.wrap(
                    providerManager.getProviderByType(providerSetting),
                    UsageTag(UsageSource.MEMORY),
                ),
                providerSetting = providerSetting,
                messages = listOf(
                    UIMessage.user(
                        buildMemoryConsolidationInput(
                            files = files,
                            conversations = batches.map { it.input },
                        )
                    )
                ),
                tools = tools,
                stream = false,
                maxSteps = MAX_STEPS,
                retry = settings.retryPolicy(),
            ),
            hooks = hooks,
        ).filterIsInstance<AgentEvent.Finished>().single()
        if (finished.reason == AgentFinishReason.StepLimitReached) {
            Logging.log(TAG, "consolidate $memoryId: stopped after $MAX_STEPS steps")
        }

        // 生成中途失败会抛出，走不到这里：进度不推进，下次连同新的轮次一起重试
        val advanced = batches.filter { batch ->
            canReadConversation(batch.conversation.id) &&
                batch.pending.consolidatedThrough?.let { advance(batch.conversation.id, it) } == true
        }

        val steps = finished.message.getTools()
        val touched = steps.mapNotNull { it.memoryWritePath() }
            .map { MemoryFile.normalizePath(it) ?: it }
            .distinct()
        val remaining = memoryRepository.getFiles(memoryId).associateBy { it.path }
        return MemoryConsolidationRun(
            memoryId = memoryId,
            finishedAt = System.currentTimeMillis(),
            fullReview = fullReview,
            changedPaths = touched.filter { it in remaining },
            deletedPaths = touched.filterNot { it in remaining },
            titles = touched.mapNotNull { path -> remaining[path]?.let { path to it.title } }.toMap(),
            advancedConversations = advanced.map { it.conversation.id }.toSet(),
        )
    }

    private suspend fun loadPendingTurns(conversation: Conversation): PendingMemoryTurns {
        val messages = conversation.dialogueMessages()
        val consolidatedAt = consolidationDao.getConsolidatedAt(conversation.id.toString())
            // 第一次见到这个对话：定下从哪里开始整理并记下来，这之后的轮次一轮都不会被跳过
            ?: initialMemoryProgress(messages).also { advance(conversation.id, it) }
        val pending = pendingMemoryTurns(
            messages = messages,
            updatedAt = conversation.updateAt.toEpochMilli(),
            consolidatedAt = consolidatedAt,
        )
        // 没有新的轮次（比如只是重新生成了回复）也推进进度，免得每次扫描都把它读出来
        if (pending.turns.isEmpty()) pending.consolidatedThrough?.let { advance(conversation.id, it) }
        return pending
    }

    // 返回进度是否写进去了
    private suspend fun advance(conversationId: Uuid, consolidatedAt: Long): Boolean = runCatchingCancellable {
        consolidationDao.upsert(MemoryConsolidationEntity(conversationId.toString(), consolidatedAt))
    }.onFailure {
        // 对话在整理期间被删掉时外键约束会拒绝写入
        Logging.log(TAG, formatExceptionForLog("memory.advance-progress", it))
    }.isSuccess
}

/** 候选助手由写入规则决定，而不是从只读共享范围推导。真正权限按每条会话的固定配置复核。 */
private fun Settings.consolidationAssistants(memoryId: String): List<Assistant> = assistants.filter { assistant ->
    assistant.enableMemory && when {
        memoryId == MemoryRepository.GLOBAL_MEMORY_ID -> assistant.useGlobalMemory
        memoryId.startsWith(MemoryScopes.PROJECT_PREFIX) -> !assistant.useGlobalMemory && assistant.writeToProjectMemory
        else -> !assistant.useGlobalMemory && assistant.id.toString() == memoryId
    }
}

/** 已固定的空项目不同于尚未固定；已删除的项目则拒绝整理，不改写进另一库。 */
internal suspend fun consolidationMemoryScope(
    assistant: Assistant,
    config: ConversationConfig?,
    workspaceExists: suspend (Uuid) -> Boolean,
): String? {
    if (!assistant.enableMemory) return null
    if (assistant.useGlobalMemory || !assistant.writeToProjectMemory) return assistant.memoryId
    val workspace = if (config == null) assistant.workspaceId else config.workspaceId
    if (workspace == null) return assistant.id.toString()
    return MemoryScopes.projectScope(workspace).takeIf { workspaceExists(workspace) }
}

private class Batch(val conversation: Conversation, val pending: PendingMemoryTurns) {
    val input: MemoryConsolidationConversation by lazy {
        val messages = conversation.dialogueMessages().withIndex().filterNot { it.value.isContextCheckpoint }
        val firstPosition = pending.turns.first().position
        MemoryConsolidationConversation(
            id = conversation.id.toString(),
            title = conversation.title,
            recentContext = messages
                .filter { it.index < firstPosition }
                .takeLast(RECENT_CONTEXT_MESSAGES)
                .toMemoryTranscript(RECENT_CONTEXT_MESSAGE_LENGTH, RECENT_CONTEXT_MESSAGE_LENGTH),
            newTurns = pending.turns
                .flatMap { it.messages }
                .toMemoryTranscript(USER_MESSAGE_LENGTH, ASSISTANT_MESSAGE_LENGTH),
        )
    }
}

// 超出的对话留在待整理里，这次整理完后会接着处理；至少带上一个，否则永远轮不到
private fun List<Batch>.withinTranscriptBudget(): List<Batch> {
    var length = 0
    return take(MAX_CONVERSATIONS_PER_RUN).filterIndexed { index, batch ->
        length += batch.input.newTurns.length
        index == 0 || length <= MAX_TRANSCRIPT_LENGTH
    }
}

// 依次用记忆整理模型、快速模型，推理强度跟着用上的那个；整理要调用工具，都不支持时退回对话模型
private fun Settings.consolidationModel(
    conversation: Conversation?,
    assistant: Assistant,
): Pair<Model, ReasoningLevel>? {
    fun toolModel(id: Uuid?) = id?.let { findModelById(it) }?.takeIf { ModelAbility.TOOL in it.abilities }
    val (model, reasoningLevel) = toolModel(memoryModelId)?.let { it to memoryModelReasoningLevel }
        ?: toolModel(fastModelId)?.let { it to fastModelReasoningLevel }
        ?: (conversation?.let { getChatModelOf(it) } ?: findModelById(assistant.chatModelId ?: chatModelId))
            ?.let { it to fastModelReasoningLevel }
        ?: return null
    return model.copy(tools = emptySet()) to reasoningLevel
}

/**
 * 依次检查 [candidates]，收集前 [limit] 个确实有待整理轮次的。
 *
 * 数量上限要在确认之后才算：候选是按更新时间粗筛的，重新生成过回复、最后一轮没结束的对话都在里面，
 * 先截断再确认的话，排在它们后面真正有新轮次的对话会一直轮不到。
 */
internal suspend fun <T> collectPending(
    candidates: List<T>,
    limit: Int,
    check: suspend (T) -> PendingMemoryConversation?,
): List<PendingMemoryConversation> {
    val found = mutableListOf<PendingMemoryConversation>()
    for (candidate in candidates) {
        if (found.size >= limit) break
        check(candidate)?.let(found::add)
    }
    return found
}

/**
 * 一轮对话：一条用户消息和它之后直到下一条用户消息之前的回复，消息带着在对话里的位置。
 * 空闲时的运行时通知也存成用户消息，同样单独成一轮。
 */
internal class MemoryTurn(val messages: List<IndexedValue<UIMessage>>) {
    val position: Int get() = messages.first().index
    val userMessage: UIMessage get() = messages.first().value

    // 回复还没出来，或者停在等待工具审批上
    val isFinished: Boolean
        get() = messages.last().value.let { last ->
            last.role == MessageRole.ASSISTANT && last.getTools().all { it.isExecuted }
        }
}

internal class PendingMemoryTurns(
    /** 这次要整理的轮次，积压多时只是最早的一批 */
    val turns: List<MemoryTurn>,
    /** 还没整理的总轮数，不小于 [turns] 的数量 */
    val totalTurns: Int,
    /** 整理完 [turns] 后进度应推进到的时间，没有可推进的内容时为 null */
    val consolidatedThrough: Long?,
)

// 按用户消息切成轮；压缩检查点是模型写的摘要，不是用户说的话。
// 通知单独成一轮，没有用户文字所以不会交给整理器；并进上一轮的话，没等到回复的通知会让上一轮一直算没结束
private fun memoryTurnsOf(messages: List<UIMessage>): List<MemoryTurn> {
    val indexed = messages.withIndex().filterNot { it.value.isContextCheckpoint }
    val starts = indexed.indices.filter { indexed[it].value.role == MessageRole.USER }
    return starts.mapIndexed { i, start ->
        MemoryTurn(indexed.subList(start, starts.getOrElse(i + 1) { indexed.size }))
    }
}

// 只发了图片之类没有文字的轮次没有可提取的内容
private val MemoryTurn.hasUserText: Boolean get() = userMessage.toText().isNotBlank()

/**
 * 第一次跟踪一个对话时的整理进度：只回看最近 [MAX_TURNS_PER_CONVERSATION] 轮。
 *
 * 助手后来才开启记忆，或者对话是导入的，都可能带着很长的历史，不该全部交给模型。
 * 只有这里会略过旧的轮次；进度定下来之后，它后面的内容都会被整理到。
 */
internal fun initialMemoryProgress(
    messages: List<UIMessage>,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
): Long {
    val first = memoryTurnsOf(messages).filter { it.hasUserText }.takeLast(MAX_TURNS_PER_CONVERSATION).firstOrNull()
        ?: return 0
    return first.userMessage.createdAt.toInstant(timeZone).toEpochMilliseconds() - 1
}

/**
 * 从 [messages]（当前分支上用户和助手的消息）里找出 [consolidatedAt] 之后新增的轮次。
 *
 * 按用户消息的创建时间判断而不是按下标：重新生成不会改用户消息的时间，所以不会重复整理；
 * 编辑用户消息会产生一条新消息，会被当作新的一轮。
 */
internal fun pendingMemoryTurns(
    messages: List<UIMessage>,
    updatedAt: Long,
    consolidatedAt: Long,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
): PendingMemoryTurns {
    fun UIMessage.time() = createdAt.toInstant(timeZone).toEpochMilliseconds()

    val turns = memoryTurnsOf(messages)
    var pending = turns.filter { it.userMessage.time() > consolidatedAt }
    var consolidatedThrough = maxOf(updatedAt, turns.lastOrNull()?.messages?.last()?.value?.time() ?: 0)
    val last = turns.lastOrNull()
    if (last != null && !last.isFinished) {
        // 最后一轮还没结束：留到下次，进度停在它前面
        pending = pending.filter { it !== last }
        consolidatedThrough = last.userMessage.time() - 1
    }

    pending = pending.filter { it.hasUserText }
    val batch = pending.take(MAX_TURNS_PER_CONVERSATION)
    if (batch.isNotEmpty()) {
        val batchEnd = batch.last().userMessage.time()
        // 积压超过一次能处理的量（比如模型连续失败）时从最早的开始，进度只推进到这一批为止，
        // 剩下的留给下一次；如果直接推进到对话末尾，没交给模型的轮次就再也不会被整理了
        pending.drop(batch.size).firstOrNull { it.userMessage.time() > batchEnd }?.let { next ->
            consolidatedThrough = next.userMessage.time() - 1
        }
        // 交给模型的轮次一定要算整理过。时间相同的轮次靠进度分不开（导入的对话可能整段都是同一个时间），
        // 进度停在它们前面的话就推不动了，同一批会被一遍遍地整理
        consolidatedThrough = maxOf(consolidatedThrough, batchEnd)
    }

    return PendingMemoryTurns(
        turns = batch,
        totalTurns = pending.size,
        consolidatedThrough = consolidatedThrough.takeIf { it > consolidatedAt },
    )
}

/**
 * 转成给整理器看的文本，每条消息带上位置编号，方便它用 conversation_read 读被截断的部分。
 *
 * 主对话里按用户要求改过记忆的地方单独标一行，整理器要以用户的明确修改为准。
 */
internal fun List<IndexedValue<UIMessage>>.toMemoryTranscript(userLength: Int, assistantLength: Int): String =
    flatMap { (position, message) ->
        val maxLength = if (message.role == MessageRole.USER) userLength else assistantLength
        val text = message.toText().trim().let { if (it.length > maxLength) it.take(maxLength) + "..." else it }
        val memoryWrites = message.getTools().mapNotNull { tool ->
            tool.memoryWritePath()?.let { "[assistant updated memory: ${tool.toolName} $it]" }
        }
        listOfNotNull("[${message.role.name} #$position]: $text".takeIf { text.isNotEmpty() }) + memoryWrites
    }.joinToString("\n\n")
