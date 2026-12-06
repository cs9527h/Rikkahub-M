package me.rerere.rikkahub.data.ai

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import me.rerere.ai.agent.AgentHooks
import me.rerere.ai.agent.AgentRequest
import me.rerere.ai.agent.FailoverTarget
import me.rerere.ai.agent.RetryPolicy
import me.rerere.ai.agent.StepRequest
import me.rerere.ai.agent.expandNotices
import me.rerere.ai.agent.withRetry
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.limitContext
import me.rerere.common.util.formatExceptionForLog
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.diagnostics.PromptPrefixAudit
import me.rerere.rikkahub.data.ai.memory.MemoryRecallStore
import me.rerere.rikkahub.data.ai.memory.RecallResult
import me.rerere.rikkahub.utils.DiagnosticsMetrics
import me.rerere.rikkahub.data.ai.memory.MemoryScopes
import me.rerere.rikkahub.data.ai.memory.ContinuityInjection
import me.rerere.rikkahub.data.ai.memory.RecentThreadSource
import me.rerere.rikkahub.data.ai.memory.RoomRecentThreadSource
import me.rerere.rikkahub.data.ai.memory.buildContinuityInjection
import me.rerere.rikkahub.data.ai.memory.isRecallUser
import me.rerere.rikkahub.data.ai.memory.recalledFiles
import me.rerere.rikkahub.data.ai.memory.withContinuityInjection
import me.rerere.rikkahub.data.ai.prompts.buildMemoryToolRules
import me.rerere.rikkahub.data.ai.transformers.Base64ImageToLocalFileTransformer
import me.rerere.rikkahub.data.ai.transformers.DocumentAsPromptTransformer
import me.rerere.rikkahub.data.ai.transformers.InputMessageTransformer
import me.rerere.rikkahub.data.ai.transformers.OcrTransformer
import me.rerere.rikkahub.data.ai.transformers.OutputMessageTransformer
import me.rerere.rikkahub.data.ai.transformers.PlaceholderTransformer
import me.rerere.rikkahub.data.ai.transformers.PromptInjectionTransformer
import me.rerere.rikkahub.data.ai.transformers.RegexOutputTransformer
import me.rerere.rikkahub.data.ai.transformers.TemplateTransformer
import me.rerere.rikkahub.data.ai.transformers.ThinkTagTransformer
import me.rerere.rikkahub.data.ai.transformers.TimeReminderTransformer
import me.rerere.rikkahub.data.ai.transformers.WorkspaceReminderTransformer
import me.rerere.rikkahub.data.ai.transformers.onGenerationFinish
import me.rerere.rikkahub.data.ai.transformers.transformThinkTags
import me.rerere.rikkahub.data.ai.transformers.transforms
import me.rerere.rikkahub.data.ai.transformers.visualTransforms
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.findProvider
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.entity.MemoryRecallRecord
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.getAssistantOf
import me.rerere.rikkahub.data.model.getChatModelOf
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import kotlin.time.Clock
import kotlin.uuid.Uuid

private const val TAG = "ChatRequestFactory"

/**
 * 一轮对话的请求上下文，按会话固定的配置解析一次。
 *
 * 正常对话和压缩用同一份上下文组装请求，系统提示词、工具定义、参数和 sessionId 都相同，
 * 压缩请求的前缀才能和上一轮对话一致，命中提示词缓存。
 */
class ChatTurnContext(
    val settings: Settings,
    val assistant: Assistant,
    val model: Model,
    val providerSetting: ProviderSetting,
    val conversationId: Uuid,
    val conversationSystemPrompt: String?,
    val workspaceCwd: String?,
    val tools: List<Tool>,
) {
    internal var recall: TurnRecall? = null
}

/**
 * 这一轮给哪条用户消息做过召回。[continuity] 为 null 表示这轮没有可注入的内容，
 * 记下来是为了同一轮的多步工具调用不必重复扫描记忆库和最近会话。
 */
internal class TurnRecall(
    val userId: Uuid,
    val projectWorkspaceId: Uuid?,
    val sharedMemoryScopeIds: List<String>,
    val continuity: ContinuityInjection?,
)

/** 把会话变成发给模型的请求：系统提示词、上下文裁剪、输入输出转换都在这里 */
class ChatRequestFactory internal constructor(
    private val context: Context,
    private val providerManager: ProviderManager,
    private val usageRecorder: UsageRecorder,
    /**
     * 本轮的工具体。只在这里收成一个函数，是为了让请求前缀用例能在真实请求装配路径上
     * 给出受控的工具列表（工具说明属于系统前缀），不必连带构造 MCP、技能、工作区等一整套工厂。
     */
    private val createTools: suspend (
        settings: Settings,
        assistant: Assistant,
        model: Model,
        conversationId: Uuid,
        workspaceCwd: String?,
    ) -> List<Tool>,
    private val memoryRepository: MemoryRepository,
    private val historyDatabase: AppDatabase,
    /** 近期连续性只读本地有界页；默认实现走 Room，用例可以换成固定数据。 */
    private val recentThreadSource: RecentThreadSource? = RoomRecentThreadSource(historyDatabase),
    /**
     * 决定发出去正文的输入转换链，按顺序执行。默认链见 [defaultInputTransformers]；
     * 请求前缀用例可以用同一实现的一个子集直接驱动装配路径。
     */
    private val inputTransformers: List<InputMessageTransformer> = defaultInputTransformers(),
) {
    private val outputTransformers: List<OutputMessageTransformer> = listOf(
        ThinkTagTransformer,
        Base64ImageToLocalFileTransformer,
        RegexOutputTransformer,
    )

    /** 注入逻辑只通过这两个方法读记忆库，作用域由调用方给定的助手决定 */
    private val memoryRecallStore = object : MemoryRecallStore {
        override suspend fun search(scope: String, query: String): RecallResult {
            // #638：只记耗时与候选数量两个数值，不记查询词、不记命中正文。
            val startedAt = System.nanoTime()
            val result = memoryRepository.searchRecallWithDiagnostics(scope, query)
            DiagnosticsMetrics.record(
                DiagnosticsMetrics.MetricId.MEMORY_RECALL_MS,
                (System.nanoTime() - startedAt) / 1_000_000,
            )
            DiagnosticsMetrics.increment(
                DiagnosticsMetrics.MetricId.MEMORY_RECALL_CANDIDATES,
                result.files.size.toLong(),
            )
            return result
        }

        override suspend fun file(scope: String, path: String) = memoryRepository.getFile(scope, path)

        override suspend fun list(scope: String, prefix: String, limit: Int) =
            memoryRepository.listForChat(scope, prefix, limit)
    }

    private suspend fun recallForTurn(turn: ChatTurnContext, user: UIMessage, hasTools: Boolean): TurnRecall {
        val assistant = turn.assistant
        // Pinned and explicitly shared projects can both outlive their Workspace row.
        // Recheck each distinct workspace on each tool step, before reusing turn recall.
        val liveness = mutableMapOf<String, Boolean>()
        suspend fun workspaceIsLive(id: String): Boolean = liveness.getOrPut(id) {
            id.isNotBlank() && historyDatabase.workspaceDao().getById(id) != null
        }
        val projectWorkspaceId = assistant.workspaceId
            ?.takeUnless { assistant.useGlobalMemory }
            ?.takeIf { workspaceIsLive(it.toString()) }
        val sharedMemoryScopeIds = if (assistant.useGlobalMemory) {
            emptyList()
        } else {
            assistant.sharedMemoryScopeIds.filter { scope ->
                !scope.startsWith(MemoryScopes.PROJECT_PREFIX) ||
                    workspaceIsLive(scope.removePrefix(MemoryScopes.PROJECT_PREFIX))
            }
        }
        turn.recall?.takeIf {
            it.userId == user.id && it.projectWorkspaceId == projectWorkspaceId &&
                it.sharedMemoryScopeIds == sharedMemoryScopeIds
        }?.let {
            // #638：同一轮多步工具循环复用召回，命中率能直接反映这层缓存是否起作用。
            DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.MEMORY_CACHE_HIT)
            return it
        }
        DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.MEMORY_CACHE_MISS)

        // 项目模式但项目已被删除/未绑定：整轮没有记忆，不把个人库顶上。缓存键仍是 null，
        // 所以同一消息在项目恢复前不会复用上一次的个人库召回。
        if (!assistant.useGlobalMemory && assistant.writeToProjectMemory && projectWorkspaceId == null) {
            return TurnRecall(user.id, projectWorkspaceId, sharedMemoryScopeIds, null).also { turn.recall = it }
        }

        val recallAssistant = assistant.copy(
            workspaceId = projectWorkspaceId,
            sharedMemoryScopeIds = sharedMemoryScopeIds,
        )
        // 固定人格由系统提示词保证；这里只算核心关系、近期衔接与动态长期记忆三层，
        // 三者共用 assistant.memoryRecallTokenBudget，不额外增加模型调用。
        val continuity = buildContinuityInjection(
            assistant = recallAssistant,
            query = user.toText(),
            hasTools = hasTools,
            store = memoryRecallStore,
            conversationId = turn.conversationId,
            projectAvailable = projectWorkspaceId != null,
            recentSource = recentThreadSource,
        )
        // #638：按实际发出的注入正文估算 Token，超预算时注入器已经截断，这里记录的就是真实注入量。
        continuity?.let {
            DiagnosticsMetrics.increment(
                DiagnosticsMetrics.MetricId.MEMORY_RECALL_INJECTED_TOKENS,
                it.tokens.toLong(),
            )
        }
        return TurnRecall(user.id, projectWorkspaceId, sharedMemoryScopeIds, continuity).also { turn.recall = it }
    }

    /** 解析本轮的助手、模型、记忆和工具；MCP 服务名不合法时抛出 InvalidMcpServerNamesException */
    suspend fun createContext(settings: Settings, conversation: Conversation): ChatTurnContext {
        // 模型、思考级别、搜索、工具等以会话上固定的配置为准
        val assistant = settings.getAssistantOf(conversation)
        val model = settings.getChatModelOf(conversation)
            ?: throw IllegalStateException("No chat model selected")
        val provider = model.findProvider(settings.providers) ?: error("Provider not found")
        return ChatTurnContext(
            settings = settings,
            assistant = assistant,
            model = model,
            providerSetting = provider,
            conversationId = conversation.id,
            conversationSystemPrompt = conversation.customSystemPrompt,
            workspaceCwd = conversation.workspaceCwd,
            tools = createTools(
                settings,
                assistant,
                model,
                conversation.id,
                conversation.workspaceCwd,
            ),
        )
    }

    /**
     * 本轮交给 runAgent 的请求和钩子。[messages] 的最后一条是助手消息时从它继续，否则新建一条助手消息。
     * [processingStatus] 用来显示 OCR 这类输入转换的进度；[takePendingParts] 取出要在请求模型前写进助手消息的通知。
     * [pauseAfterTools] 在一批工具执行完之后调用，返回 true 时这次运行以 Paused 结束。
     */
    fun createAgent(
        turn: ChatTurnContext,
        messages: List<UIMessage>,
        processingStatus: MutableStateFlow<String?>,
        takePendingParts: suspend () -> List<UIMessagePart> = { emptyList() },
        pauseAfterTools: (UIMessage) -> Boolean = { false },
        onToolExecutionStarted: suspend () -> Unit = {},
    ): Pair<AgentRequest, AgentHooks> {
        // 备用模型只在用户显式选过、并且与主模型不同时才生效；模型被删除或提供商不可用时静默关闭。
        // 用量仍记在同一条 CHAT 账上：失败的请求没有 usage，成功的那次只记一次。
        val fallbackModel = turn.assistant.fallbackModelId
            ?.takeIf { it != turn.model.id }
            ?.let { turn.settings.findModelById(it) }
        val fallbackProvider = fallbackModel?.findProvider(turn.settings.providers)
        val failover = if (fallbackModel != null && fallbackProvider != null) {
            FailoverTarget(
                provider = usageRecorder.wrap(
                    providerManager.getProviderByType(fallbackProvider),
                    UsageTag(UsageSource.CHAT, turn.assistant.id, turn.conversationId),
                ),
                providerSetting = fallbackProvider,
                model = fallbackModel,
            )
        } else {
            null
        }
        val request = AgentRequest(
            provider = usageRecorder.wrap(
                providerManager.getProviderByType(turn.providerSetting),
                UsageTag(UsageSource.CHAT, turn.assistant.id, turn.conversationId),
            ),
            providerSetting = turn.providerSetting,
            messages = messages,
            tools = turn.tools,
            stream = turn.assistant.streamOutput,
            retry = turn.settings.retryPolicy(),
            failover = failover,
        )
        val hooks = object : AgentHooks {
            override suspend fun prepareStep(messages: List<UIMessage>): StepRequest {
                Log.i(TAG, "prepareStep: ${turn.model.id}")
                return buildStep(turn, messages, processingStatus, recordRecall = true)
            }

            override suspend fun previewStep(message: UIMessage, newPartsFrom: Int) =
                message.transformNewParts(newPartsFrom) {
                    it.visualTransforms(outputTransformers, context, turn.model, turn.assistant, turn.settings)
                }

            override suspend fun finishStep(message: UIMessage, newPartsFrom: Int) =
                message.transformNewParts(newPartsFrom) {
                    it.transforms(outputTransformers, context, turn.model, turn.assistant, turn.settings)
                        .visualTransforms(outputTransformers, context, turn.model, turn.assistant, turn.settings)
                        .onGenerationFinish(outputTransformers, context, turn.model, turn.assistant, turn.settings)
                }

            override suspend fun pendingParts() = takePendingParts()

            override suspend fun onToolExecutionStarted(message: UIMessage, tool: UIMessagePart.Tool) {
                onToolExecutionStarted()
            }

            override suspend fun shouldPause(message: UIMessage) = pauseAfterTools(message)
        }
        return request to hooks
    }

    /**
     * 生成压缩摘要。
     *
     * 请求按正常对话组装（系统提示词、工具定义、参数和 sessionId 都相同），只在末尾追加压缩指令，
     * 前缀与上一轮对话一致，可以命中提示词缓存，模型也能看到工具调用和结果。
     * 工具定义必须保留：它属于请求前缀，去掉或改动 tool_choice 都会让缓存失效。
     */
    suspend fun generateCompressionSummary(
        turn: ChatTurnContext,
        messages: List<UIMessage>,
        compressPrompt: String,
    ): String {
        // 组装请求要把全部历史过一遍输入转换器，长对话要算好几秒：不能放在调用方的主线程上，
        // 这段纯计算里也检查不到取消。放进独立的协程，调用方取消时 await 立刻返回、不用等它算完；
        // 没算完的那份同时被取消，在下一个挂起点停下，最迟在发出请求之前
        val work = CoroutineScope(Dispatchers.IO).async { requestCompressionSummary(turn, messages, compressPrompt) }
        return try {
            work.await()
        } finally {
            work.cancel()
        }
    }

    private suspend fun requestCompressionSummary(
        turn: ChatTurnContext,
        messages: List<UIMessage>,
        compressPrompt: String,
    ): String {
        val (requestMessages, params) = buildStep(turn, messages)
        // 压缩指令不经过输入转换器，模板转换器会把其中的花括号当成模板语法
        val result = withRetry(
            policy = turn.settings.retryPolicy(),
            onRetry = { Log.w(TAG, "Compression request failed, retrying in ${it.delay}", it.cause) },
        ) {
            usageRecorder.wrap(
                providerManager.getProviderByType(turn.providerSetting),
                UsageTag(UsageSource.COMPRESSION, turn.assistant.id, turn.conversationId),
            ).generateText(
                providerSetting = turn.providerSetting,
                messages = requestMessages + UIMessage.user(compressPrompt),
                // 助手的输出上限是给聊天回复定的，结构化摘要写不完会被截断；max_tokens 不属于请求前缀，改了不影响缓存
                params = params.copy(maxTokens = null, currentUserMessageId = null),
            )
        }
        val summary = result.message.compressionSummaryOrNull()
            ?: error(context.getString(R.string.chat_page_compress_tool_call_response))
        return summary.ifBlank { error("Failed to generate compressed summary") }
    }

    /** 一步请求实际发出的消息和参数；正常对话和压缩共用，二者的请求前缀必须一致才能命中提示词缓存 */
    private suspend fun buildStep(
        turn: ChatTurnContext,
        messages: List<UIMessage>,
        processingStatus: MutableStateFlow<String?> = MutableStateFlow(null),
        recordRecall: Boolean = false,
    ): StepRequest {
        val assistant = turn.assistant
        val hasTools = ModelAbility.TOOL in turn.model.abilities
        val system = buildSystemPrompt(
            assistant = assistant,
            conversationSystemPrompt = turn.conversationSystemPrompt,
            tools = turn.tools,
            model = turn.model,
            messages = messages,
        )
        val baseMessages = buildBaseMessages(
            systemPrompt = system,
            messages = messages,
            contextMessageLimit = assistant.contextMessageLimit,
        ).transforms(
            transformers = inputTransformers,
            context = context,
            model = turn.model,
            assistant = assistant,
            settings = turn.settings,
            processingStatus = processingStatus,
            workspaceCwd = turn.workspaceCwd,
        ).expandNotices()
        // Keep the original question for retrieval, but only if it survived request preparation.
        // Transforms may insert synthetic user notices; these aren't substitute recall targets.
        val latestUser = messages.lastOrNull { it.isRecallUser }
            ?.takeIf { source -> baseMessages.any { it.id == source.id && it.isRecallUser } }
        // 关掉记忆时连检索都不做；打开时同一轮的多步共用一次召回
        val recall = if (assistant.enableMemory && latestUser != null) {
            recallForTurn(turn, latestUser, hasTools)
        } else {
            null
        }
        val continuity = recall?.continuity
        if (continuity != null && latestUser != null && recordRecall && assistant.recordMemoryUsage) {
            val reads = baseMessages.dropWhile { it.id != latestUser.id }.flatMap { message ->
                message.getTools().flatMap { it.recalledFiles() }
            }.distinctBy { it.path }
            val dynamic = continuity.dynamic
            try {
                val database = historyDatabase
                database.withTransaction {
                    val dao = database.historyMemoryDao()
                    dao.recordRecall(MemoryRecallRecord(
                        "${turn.conversationId}:${latestUser.id}", continuity.scope,
                        turn.conversationId.toString(), System.currentTimeMillis(),
                        Json.encodeToString(continuity.paths), Json.encodeToString(continuity.excerpts),
                        Json.encodeToString(reads.map { it.path }),
                        (continuity.prompt.length + reads.sumOf { it.content.length } + 1) / 2,
                        dynamic?.elapsedMillis ?: 0L,
                        query = dynamic?.query ?: latestUser.toText().take(200),
                        considered = dynamic?.considered ?: 0,
                        filtered = dynamic?.filtered ?: 0,
                        broad = dynamic?.broad ?: false,
                        filterReasons = Json.encodeToString(dynamic?.filterReasons ?: emptyMap()),
                    ))
                    dao.trimRecalls(continuity.scope)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                Log.w(TAG, formatExceptionForLog("memory.save-recall-diagnostics", error))
            }
        }
        // 三层连续性内容合并成一条合成消息，紧跟本轮问题之后：问题本身保持逐字不变（下一轮它仍是可复用前缀），
        // 随问题变化的内容全部落在尾巴上；多步工具调用之间位置固定，不会前后漂移。
        val requestMessages = baseMessages.withContinuityInjection(continuity, latestUser?.id)
        if (BuildConfig.DEBUG) {
            // 只记录条数、角色/长度结构和哈希；不落正文、工具参数或密钥。
            PromptPrefixAudit.observe(turn.conversationId, requestMessages)?.let { report ->
                Log.d(
                    TAG,
                    "prefix common=${report.commonPrefix}/${report.previousMessages} " +
                        "firstDivergence=${report.firstDivergence} " +
                        "hash=${report.previousHash.take(12)}->${report.currentHash.take(12)}",
                )
            }
        }
        val params = TextGenerationParams(
            model = turn.model,
            temperature = assistant.temperature,
            topP = assistant.topP,
            maxTokens = assistant.maxTokens,
            tools = turn.tools,
            reasoningLevel = assistant.reasoningLevel,
            customHeaders = buildList {
                addAll(assistant.customHeaders)
                addAll(turn.model.customHeaders)
            },
            customBody = buildList {
                addAll(assistant.customBodies)
                addAll(turn.model.customBodies)
            },
            sessionId = turn.conversationId.toString(),
            currentUserMessageId = messages.lastOrNull { it.role == MessageRole.USER }?.id?.toString(),
        )
        return StepRequest(requestMessages, params)
    }
}

/**
 * 组装请求最前面的系统提示词：人设 + 工具说明 + 记忆写入规则。
 *
 * 抽成纯函数是为了让「最终发出去的字节」能被用例直接驱动：这一段是缓存前缀的头部，
 * 任何随轮次变化的东西都不能进来。
 */
internal fun buildSystemPrompt(
    assistant: Assistant,
    conversationSystemPrompt: String?,
    tools: List<Tool>,
    model: Model,
    messages: List<UIMessage>,
): String = buildString {
    val effectiveSystemPrompt =
        if (assistant.allowConversationSystemPrompt && !conversationSystemPrompt.isNullOrBlank()) {
            conversationSystemPrompt
        } else {
            assistant.systemPrompt
        }
    if (effectiveSystemPrompt.isNotBlank()) {
        append(effectiveSystemPrompt)
    }

    // 工具prompt
    tools.forEach { tool ->
        appendLine()
        append(tool.systemPrompt(model, messages))
    }

    // 记忆写入规则与具体问题无关：放在系统消息里保持逐字稳定，
    // 每轮变化的召回结果作为紧随本轮问题的一条合成消息发出，不进系统消息。
    if (assistant.enableMemory && ModelAbility.TOOL in model.abilities) {
        appendLine()
        append(buildMemoryToolRules())
    }
}

/** 系统消息 + 截断后的历史；召回注入在转换链之后另行追加 */
internal fun buildBaseMessages(
    systemPrompt: String,
    messages: List<UIMessage>,
    contextMessageLimit: Int,
): List<UIMessage> = buildList {
    if (systemPrompt.isNotBlank()) {
        add(UIMessage.system(prompt = systemPrompt).copy(isSynthetic = true))
    }
    addAll(messages.limitContext(contextMessageLimit).withContinuationHint())
}

/** 应用默认的输入转换链：时间提醒 → 提示词注入 → 占位符 → 文档/OCR → 模板 → 工作区提示 */
internal fun defaultInputTransformers(
    templateTransformer: TemplateTransformer? = null,
    workspaceRepository: WorkspaceRepository? = null,
): List<InputMessageTransformer> = buildList {
    add(TimeReminderTransformer)
    add(PromptInjectionTransformer)
    add(PlaceholderTransformer)
    add(DocumentAsPromptTransformer)
    add(OcrTransformer)
    templateTransformer?.let(::add)
    workspaceRepository?.let { add(WorkspaceReminderTransformer(it)) }
}

private const val CONTINUATION_HINT =
    "The conversation history before this point was replaced by the summary above. " +
        "If a task was in progress, continue it from where it left off: do not reply to the summary itself, " +
        "and do not ask the user to repeat anything."

/**
 * 检查点后面不是用户消息时（一轮中途压缩，后面直接是助手的回复或什么都没有），告诉模型接着干活，
 * 否则它会把摘要当成用户发来的内容去回应。
 *
 * 按"后面不是用户消息"而不是"在末尾"判断：这一轮之后的请求里检查点仍然带着这段话，前缀不变，不影响提示词缓存。
 */
internal fun List<UIMessage>.withContinuationHint(): List<UIMessage> {
    val index = indexOfLast { it.isContextCheckpoint }
    if (index < 0 || getOrNull(index + 1)?.role == MessageRole.USER) return this
    val checkpoint = this[index]
    return toMutableList().also {
        it[index] = checkpoint.copy(parts = checkpoint.parts + UIMessagePart.Text(CONTINUATION_HINT))
    }
}

/**
 * 取出压缩请求回复里的摘要正文。
 *
 * 指令要求不调用工具，模型仍可能发起调用。这时附带的文本只是"我先看看文件"之类的说明，
 * 当成摘要保存会让之后的请求丢掉全部历史，所以返回 null 交给调用方报错。
 * 压缩请求不经过输出转换器，正文开头的 <think> 思考内容也要在这里剥掉，否则会存进摘要。
 */
internal fun UIMessage.compressionSummaryOrNull(): String? {
    if (getTools().isNotEmpty()) return null
    return listOf(this)
        .transformThinkTags(now = Clock.System.now(), generationFinished = true)
        .single()
        .toText()
        .trim()
}

/**
 * 输出转换只处理这一步新生成的 part：之前步骤的内容已经处理过，再处理一遍会让正则这类改写叠加，
 * 也能让每一步开头的 <think> 都被识别出来。
 */
internal suspend fun UIMessage.transformNewParts(
    newPartsFrom: Int,
    transform: suspend (List<UIMessage>) -> List<UIMessage>,
): UIMessage {
    val transformed = transform(listOf(copy(parts = parts.drop(newPartsFrom)))).single()
    return transformed.copy(parts = parts.take(newPartsFrom) + transformed.parts)
}

/** 标题、建议、记忆整理这类后台请求的参数：只带模型自己的自定义请求头和请求体 */
internal fun backgroundTextGenerationParams(
    model: Model,
    sessionId: Uuid,
    reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
): TextGenerationParams = TextGenerationParams(
    model = model,
    reasoningLevel = reasoningLevel,
    customHeaders = model.customHeaders,
    customBody = model.customBodies,
    sessionId = sessionId.toString(),
)

internal fun Settings.retryPolicy() =
    if (networkSetting.enableAutoRetry) RetryPolicy.NETWORK else RetryPolicy.NONE
