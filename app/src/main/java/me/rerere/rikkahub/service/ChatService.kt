package me.rerere.rikkahub.service

import me.rerere.rikkahub.utils.DiagnosticsChatMetrics
import android.app.Application
import android.util.Log
import androidx.annotation.StringRes
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.completeWith
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.rerere.rikkahub.data.dailyquote.DailyQuoteDedup
import me.rerere.rikkahub.data.dailyquote.DailyQuoteGeneration
import me.rerere.rikkahub.data.dailyquote.DailyQuoteSlots
import java.time.Instant
import kotlinx.coroutines.withContext
import me.rerere.ai.agent.AgentEvent
import me.rerere.ai.agent.AgentFinishReason
import me.rerere.ai.agent.EmptyModelReplyException
import me.rerere.ai.agent.RetryAttempt
import me.rerere.ai.agent.runAgent
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.isEmptyInputMessage
import me.rerere.ai.util.httpStatus
import me.rerere.common.android.Logging
import me.rerere.common.util.formatExceptionForLog
import me.rerere.common.util.runCatchingCancellable
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.ChatRequestFactory
import me.rerere.rikkahub.data.ai.ChatTurnContext
import me.rerere.rikkahub.data.ai.ConversationMetaGenerator
import me.rerere.rikkahub.data.ai.MemoryConsolidationScheduler
import me.rerere.rikkahub.data.ai.TranslationHandler
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.memory.MemoryScopes
import me.rerere.rikkahub.data.ai.prompts.buildCompressPrompt
import me.rerere.rikkahub.data.ai.tools.InvalidMcpServerNamesException
import me.rerere.rikkahub.data.ai.tools.shouldUseExternalWebSearch
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.event.AppEvent
import me.rerere.rikkahub.data.event.AppEventBus
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.bindConfig
import me.rerere.rikkahub.data.model.cancelInterruptedTools
import me.rerere.rikkahub.data.model.deleteMessage
import me.rerere.rikkahub.data.model.editMessage
import me.rerere.rikkahub.data.model.fillModelSnapshots
import me.rerere.rikkahub.data.model.fork
import me.rerere.rikkahub.data.model.getAssistantOf
import me.rerere.rikkahub.data.model.getChatModelOf
import me.rerere.rikkahub.data.model.getStoredAssistantOf
import me.rerere.rikkahub.data.model.insertContextCheckpoint
import me.rerere.rikkahub.data.model.isAwaitingToolApproval
import me.rerere.rikkahub.data.model.lastContextTokens
import me.rerere.rikkahub.data.model.localFileUrls
import me.rerere.rikkahub.data.model.replaceUserRegexes
import me.rerere.rikkahub.data.model.selectBranch
import me.rerere.rikkahub.data.model.toMessageNode
import me.rerere.rikkahub.data.model.withAssistantUpdate
import me.rerere.rikkahub.data.model.withNodeFavorite
import me.rerere.rikkahub.data.model.withToolApproval
import me.rerere.rikkahub.data.model.withTranslation
import me.rerere.rikkahub.data.model.withoutConversationFields
import me.rerere.rikkahub.data.model.withoutUnresumableToolCalls
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.FolderRepository
import me.rerere.rikkahub.data.repository.HISTORY_PAGE_SIZE
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.web.BadRequestException
import me.rerere.rikkahub.web.NotFoundException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

private const val TAG = "ChatService"

// 一轮回复里连续调用工具可以跑很久，每隔这么久把已经执行完的步骤落一次库
private val TurnCheckpointInterval = 30.seconds

// 错误提示只留着给用户看：同样的问题反复出现会堆满列表，去重后总数也限制在这个值
private const val MAX_ERRORS = 20

data class ChatError(
    val id: Uuid = Uuid.random(),
    val title: String? = null,
    val error: Throwable,
    val conversationId: Uuid? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val solution: ChatErrorSolution? = null,
)

enum class ChatErrorSolution {
    CheckFastModelSettings,
}

/** 每日一句失败后的静默期：这段时间内不自动重试，只有手动刷新（force）会立刻再请求。 */
private const val DAILY_QUOTE_RETRY_BACKOFF_MS = 30 * 60 * 1000L

// 去重用的身份：会话、标题和错误消息都相同就算同一个问题。// 没有消息的异常（比如直接 new 出来的）退回用异常类型，免得不同的无消息错误被当成同一条
private fun ChatError.isSameProblemAs(other: ChatError): Boolean =
    conversationId == other.conversationId &&
        title == other.title &&
        (error.message ?: error.javaClass.name) ==
        (other.error.message ?: other.error.javaClass.name)

internal fun appendRecentChatError(current: List<ChatError>, incoming: ChatError): List<ChatError> =
    (current.filterNot { it.isSameProblemAs(incoming) } + incoming).takeLast(MAX_ERRORS)

class ChatService(
    private val context: Application,
    private val appScope: AppScope,
    private val appEventBus: AppEventBus,
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
    private val requestFactory: ChatRequestFactory,
    private val memoryConsolidationScheduler: MemoryConsolidationScheduler,
    private val translationHandler: TranslationHandler,
    private val metaGenerator: ConversationMetaGenerator,
    val mcpManager: McpManager,
    private val filesManager: FilesManager,
    private val folderRepository: FolderRepository,
    private val backgroundShellManager: BackgroundShellManager,
    private val memoryRepository: MemoryRepository,
) {
    /** 一次 agent 运行发给模型的消息，和回复要写进的节点 */
    private class ReplyTarget(val history: List<UIMessage>, val nodeId: Uuid) {
        /** 接着已有的助手消息写时是它的 id，新开回复时为空 */
        val continuedMessageId: Uuid? get() = history.lastOrNull()?.takeIf { it.role == MessageRole.ASSISTANT }?.id
    }

    private fun replyTargetOf(conversation: Conversation, regenerateNodeId: Uuid?): ReplyTarget {
        val nodes = conversation.messageNodes
        val history = if (regenerateNodeId != null) {
            val index = nodes.indexOfFirst { it.id == regenerateNodeId }
            check(index != -1) { "Message node $regenerateNodeId not found" }
            conversation.currentMessages.take(index)
        } else {
            conversation.currentMessages
        }
        val nodeId = when {
            history.lastOrNull()?.role == MessageRole.ASSISTANT -> nodes[history.lastIndex].id
            regenerateNodeId != null -> regenerateNodeId
            else -> Uuid.random()
        }
        return ReplyTarget(history, nodeId)
    }

    /** 一轮生成的结果 */
    private sealed interface TurnResult {
        data class Finished(val reason: AgentFinishReason) : TurnResult

        /** 没能完成：错误已经报告给用户，消息队列也已暂停 */
        data object Failed : TurnResult

        /** 局部重试的入口已失效；未改消息或启动模型请求。 */
        data object ObsoleteRetry : TurnResult
    }

    private val conversationStore = object : ConversationStore {
        override suspend fun prepareWrite(): (Conversation) -> Conversation {
            // 会话落库即视为开始，此时把助手的配置固定到会话上
            val settings = settingsStore.awaitLoaded()
            return { it.bindConfig(settings).fillModelSnapshots(settings) }
        }

        override suspend fun write(previous: Conversation?, current: Conversation) {
            requireFullHistorySnapshot(current, previous)
            if (previous == null && !conversationRepo.existsConversationById(current.id)) {
                conversationRepo.insertConversation(current)
            } else {
                conversationRepo.updateConversation(current, previous)
            }
            if (previous != null && previous.messageNodes !== current.messageNodes) {
                withContext(Dispatchers.IO) { deleteUnreferencedFiles(previous, current) }
                val currentNodeIds = current.messageNodes.mapTo(HashSet()) { it.id }
                val removedNodeIds = previous.messageNodes.map { it.id }.filterNot { it in currentNodeIds }
                if (removedNodeIds.isNotEmpty()) conversationRepo.deleteNodeFavorites(current.id, removedNodeIds)
            }
        }
    }

    private val sessionManager = ConversationSessionManager(
        scope = appScope,
        store = conversationStore,
        createInitialConversation = { id ->
            Conversation.ofId(id, assistantId = settingsStore.settingsFlow.value.getCurrentAssistant().id)
        },
        onGenerationFinished = ::onSessionGenerationFinished,
        onSessionRemoved = memoryConsolidationScheduler::onConversationLeft,
    )

    private val _errors = MutableStateFlow<List<ChatError>>(emptyList())
    val errors: StateFlow<List<ChatError>> = _errors.asStateFlow()

    fun addError(
        error: Throwable,
        conversationId: Uuid? = null,
        title: String? = null,
        solution: ChatErrorSolution? = null,
    ) {
        if (error is CancellationException) return
        val incoming = ChatError(
            title = title,
            error = error,
            conversationId = conversationId,
            solution = solution,
        )
        _errors.update { current ->
            // 同一个问题（同一会话、同一标题、同一错误消息）只保留最新一条，避免每轮失败都堆一条；
            // 太长时丢掉最旧的，队列里始终是最近的这 MAX_ERRORS 条
            appendRecentChatError(current, incoming)
        }
    }

    fun dismissError(id: Uuid) {
        _errors.update { list -> list.filter { it.id != id } }
    }

    fun clearAllErrors() {
        _errors.value = emptyList()
    }

    private val _generationDoneFlow = MutableSharedFlow<Uuid>()
    val generationDoneFlow: SharedFlow<Uuid> = _generationDoneFlow.asSharedFlow()

    private val draftAttachmentSources = DraftAttachmentReferenceSources()

    /** Read-only overlay: queued/submitting/unsaved history is visible without flushing or starting a turn. */
    fun observeManagedFileReferences(): Flow<RuntimeAttachmentReferences> = observeRuntimeAttachmentReferences(
        sessions = sessionManager.activeSessions,
        drafts = draftAttachmentSources.references,
        presets = settingsStore.settingsFlow.map(::presetAttachmentReferences).distinctUntilChanged(),
    )

    /** Register once per input VM; provider is read synchronously before any deletion decision. */
    fun registerDraftAttachmentReferenceProvider(ownerId: Uuid, provider: () -> List<UIMessagePart>) {
        draftAttachmentSources.register(ownerId, provider)
    }

    /** Call from input snapshotFlow to invalidate catalog protection when draft parts change. */
    fun updateDraftAttachmentReferences(ownerId: Uuid, parts: List<UIMessagePart>) {
        draftAttachmentSources.update(ownerId, parts)
    }

    /** Unregister on VM disposal, not merely when navigating away from a retained input VM. */
    fun clearDraftAttachmentReferences(ownerId: Uuid) {
        draftAttachmentSources.clear(ownerId)
    }

    private fun runtimeAttachmentReferenceSnapshot(): RuntimeAttachmentReferences = mergeRuntimeAttachmentReferences(
        sessions = sessionManager.activeSessions.value.mapValues { it.value.attachmentReferenceSnapshot() },
        drafts = draftAttachmentSources.snapshot(),
        presetReferences = presetAttachmentReferences(settingsStore.settingsFlow.value),
    )

    /** A truncated/invalid scan is not negative evidence: deletion callers must retain on null or failure. */
    fun protectedLocalFileReferencesOrNull(): Set<String>? = runtimeAttachmentReferenceSnapshot()
        .takeIf { it.complete }?.protectedUrls

    fun protectedLocalFileReferences(): Set<String> = checkNotNull(protectedLocalFileReferencesOrNull()) {
        "Runtime attachment references are incomplete"
    }

    fun isLocalFileReferenced(relativePath: String): Boolean = runtimeAttachmentReferenceSnapshot()
        .isLocalFileReferenced(context.filesDir, relativePath)

    fun cleanup() = runCatching {
        draftAttachmentSources.clearAll()
        sessionManager.cleanup()
    }

    init {
        appScope.launch {
            backgroundShellManager.noticeEvents.collect { event ->
                when (event) {
                    is BackgroundShellNoticeEvent.Posted -> postNotice(event.conversationId, event.key, event.notice)
                    is BackgroundShellNoticeEvent.Withdrawn ->
                        sessionManager.get(event.conversationId)?.inbox?.withdraw(event.key)
                }
            }
        }
    }

    private fun onSessionGenerationFinished(session: ConversationSession, cause: Throwable?) {
        // 取消只来自停止（已自行暂停）或删除，这里再暂停会盖掉停止后用户发送时恢复的队列
        if (cause != null && cause !is CancellationException) session.inbox.pause()
        if (session.state.value.isAwaitingToolApproval) {
            session.inbox.failReplyWaiters(context.getString(R.string.chat_page_voice_tool_approval))
        }
        appScope.launch {
            // 先压缩再处理收件箱：压缩任务结束时会再回到这里
            if (cause == null && launchAutoCompressIfNeeded(session) != null) return@launch
            // 没有页面引用、没有排队消息时，落库已完成，安全裁回最近一页；数据库仍是全量。
            // 失败和用户停止也要走这一步：这一轮失败后会话仍然停在万条全量上，页面一旦离开，
            // 那份全量就再没有理由留在内存里，而旧实现只在成功时裁剪（RM-006）。
            session.trimHistoryToRecent()
            dispatchInbox(session.id)
        }
    }

    // 保留 UI/Web 的入口，生命周期和状态查询统一交给 SessionManager。
    fun addConversationReference(conversationId: Uuid) {
        sessionManager.acquire(conversationId)
    }

    fun removeConversationReference(conversationId: Uuid) {
        sessionManager.release(conversationId)
    }

    fun getConversationFlow(conversationId: Uuid): StateFlow<Conversation> =
        sessionManager.getConversationFlow(conversationId)

    /** 会话的最新内容：已加载的以内存为准，否则读数据库 */
    suspend fun getConversation(conversationId: Uuid): Conversation? =
        sessionManager.get(conversationId)
            ?.takeIf { it.isInitialized && it.state.value.historyComplete }
            ?.state?.value
            ?: conversationRepo.getConversationById(conversationId)

    fun getGenerationJobStateFlow(conversationId: Uuid): Flow<Job?> =
        sessionManager.getGenerationJobStateFlow(conversationId)

    fun getProcessingStatusFlow(conversationId: Uuid): StateFlow<String?> =
        sessionManager.getProcessingStatusFlow(conversationId)

    fun getReplyMessageIdFlow(conversationId: Uuid): StateFlow<Uuid?> =
        sessionManager.getReplyMessageIdFlow(conversationId)

    fun getGenerationStartedAtFlow(conversationId: Uuid): StateFlow<Long?> =
        sessionManager.getGenerationStartedAtFlow(conversationId)

    fun getConversationJobs(): Flow<Map<Uuid, Job?>> = sessionManager.getConversationJobs()

    /** 任务槽里的任务在做什么，槽空着时是 null */
    fun getActivityFlow(conversationId: Uuid): Flow<SessionActivity?> =
        sessionManager.getActivityFlow(conversationId)

    private fun launchGenerationJob(
        conversationId: Uuid,
        keepAliveInBackground: Boolean = true,
        activity: SessionActivity = SessionActivity.Generating,
        block: suspend () -> Unit,
    ): Job {
        if (!keepAliveInBackground) return appScope.launch(start = CoroutineStart.LAZY) { block() }

        return appScope.launch(start = CoroutineStart.LAZY) {
            val generationId = Uuid.random()
            // Use the session's latest assistant before a possibly stale persisted snapshot.
            // Unknown identities fall back to the app, never an unrelated selected assistant.
            val notificationAssistantId = try {
                getConversation(conversationId)?.assistantId
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            currentCoroutineContext().ensureActive()
            val foregroundStarted = ChatGenerationForegroundService.acquire(
                context = context,
                generationId = generationId,
                conversationId = conversationId,
                assistantId = notificationAssistantId,
                activity = activity,
            )
            try {
                block()
            } finally {
                if (foregroundStarted) {
                    ChatGenerationForegroundService.release(context, generationId)
                }
            }
        }
    }

    // ---- 初始化对话 ----

    suspend fun initializeConversation(conversationId: Uuid) {
        withLoadedSession(conversationId) { session ->
            settingsStore.selectAssistant(session.state.value.assistantId)
        }
    }

    private suspend fun ensureInitialized(session: ConversationSession) {
        session.initialize(
            load = { loadConversation(session.id) },
            create = { newConversation(session.id) },
        )
    }

    /** 持有会话引用并确保已加载后执行 [block]；[createIfMissing] 为 false 时数据库里没有就抛 NotFoundException */
    private suspend fun <T> withLoadedSession(
        conversationId: Uuid,
        createIfMissing: Boolean = true,
        block: suspend (ConversationSession) -> T,
    ): T = sessionManager.withSession(conversationId) { session ->
        session.initialize(
            load = { loadConversation(conversationId) },
            create = {
                if (!createIfMissing) throw NotFoundException("Conversation not found")
                newConversation(conversationId)
            },
        )
        block(session)
    }

    // 带上助手的预设消息
    private suspend fun newConversation(conversationId: Uuid): Conversation {
        val assistant = settingsStore.awaitLoaded().getCurrentAssistant()
        return Conversation.ofId(
            id = conversationId,
            assistantId = assistant.id,
            newConversation = true
        ).updateCurrentMessages(assistant.presetMessages)
    }

    // 首屏只反序列化最近一页；万条会话打开时不再把整段历史读进堆。
    private suspend fun loadConversation(conversationId: Uuid): Conversation? =
        loadConversation(conversationId, historyLimit = HISTORY_PAGE_SIZE)

    // 编辑、删除、重新生成、导出等需要完整历史时再读全量。
    private suspend fun loadFullConversation(conversationId: Uuid): Conversation? =
        loadConversation(conversationId, historyLimit = null)

    // 引入会话配置之前创建的会话没有固定配置，加载时按助手当前的值补上，之后不再随助手变化。
    private suspend fun loadConversation(conversationId: Uuid, historyLimit: Int?): Conversation? {
        val pageStart = TimeSource.Monotonic.markNow()
        val queryStart = TimeSource.Monotonic.markNow()
        val conversation = conversationRepo.getConversationById(conversationId, historyLimit)
        DiagnosticsChatMetrics.recordDbQuery(queryStart.elapsedNow().inWholeMilliseconds)
        if (conversation == null) return null
        // settingsFlow 在启动初期还是占位值，固定配置必须基于真实设置
        val bound = conversation.bindConfig(settingsStore.awaitLoaded())
        if (bound !== conversation) conversationRepo.updateConversationConfig(bound)
        // #638：只有「分页首屏」才计 chat_page_load_ms。编辑/删除/导出走的是全量读，
        // 既不是分页也不是用户等待的首屏，混进来会把 p50/p95 和消息量直方图抬到没有意义的值。
        if (historyLimit != null) {
            DiagnosticsChatMetrics.recordPageLoad(
                elapsedMs = pageStart.elapsedNow().inWholeMilliseconds,
                messageCount = bound.messageNodes.size,
            )
        }
        return bound
    }

    /** 窗口加载的会话在写库前必须补齐；已完整时是空操作。 */
    private suspend fun ensureFullHistory(session: ConversationSession) {
        if (session.state.value.historyComplete) return
        session.ensureFullHistory { loadFullConversation(session.id) }
    }

    /** 聊天页“加载更早”：按 node_index+id 键集取一页，拼到当前窗口前面。 */
    suspend fun loadOlderHistory(conversationId: Uuid): Boolean =
        withLoadedSession(conversationId) { session ->
            val current = session.state.value
            if (current.historyComplete || current.messageNodes.isEmpty()) return@withLoadedSession false
            val first = current.messageNodes.first()
            // #638：「加载更早」是真实分页路径，和首屏用同一组指标；空页只记耗时、不记条数。
            val pageStart = TimeSource.Monotonic.markNow()
            val page = conversationRepo.getOlderMessageNodes(
                uuid = conversationId,
                beforeIndex = current.historyStart,
                beforeNodeId = first.id,
            ).also { page ->
                DiagnosticsChatMetrics.recordPageLoad(
                    elapsedMs = pageStart.elapsedNow().inWholeMilliseconds,
                    messageCount = page.nodes.size,
                )
            }
            if (page.nodes.isEmpty()) {
                // 数据库里确实没有更早节点：把窗口标完整，避免按钮无限重试。
                session.replaceHistoryWindow { it.copy(historyComplete = true, historyTotal = it.historyStart) }
                false
            } else {
                session.replaceHistoryWindow { latest ->
                    // 读页期间如果另一个入口已经推进了窗口，丢弃这次结果，避免覆盖新状态或拼出重复节点。
                    if (latest.historyStart != current.historyStart) {
                        latest
                    } else {
                        latest.copy(
                            messageNodes = page.nodes + latest.messageNodes,
                            historyStart = page.startIndex,
                            historyTotal = page.totalCount,
                            historyComplete = page.complete,
                        )
                    }
                }
                true
            }
        }

    /** 供选择/导出/概览等依赖全量索引的 UI 路径显式补齐。 */
    suspend fun ensureFullHistory(conversationId: Uuid): Boolean =
        withLoadedSession(conversationId) { session ->
            ensureFullHistory(session)
            true
        }

    /**
     * 加载会话后在最新状态上修改并落库。
     * 删除消息或切换分支也可能解除工具审批阻塞，落库后重新检查队列。
     */
    private suspend fun mutate(conversationId: Uuid, transform: (Conversation) -> Conversation): Conversation =
        withLoadedSession(conversationId) { session ->
            ensureFullHistory(session)
            session.update(transform)
            session.flush().also { dispatchInbox(conversationId) }
        }

    // 只删上次落库时引用、这次落库不再引用的文件；只在内存里出现过的文件宁可漏删也不误删
    private fun deleteUnreferencedFiles(previous: Conversation, current: Conversation) {
        val session = sessionManager.get(current.id)
        val queuedFiles = (session?.inbox?.state?.value?.messages.orEmpty() +
            listOfNotNull(session?.submittingMessage))
            .flatMap { it.parts }.localFileUrls().map { it.toUri() }
        val retainedFiles = (current.files + queuedFiles).toSet()
        val deletedFiles = previous.files.filter { it !in retainedFiles }
        if (deletedFiles.isNotEmpty()) {
            filesManager.deleteChatFiles(deletedFiles)
            Log.d(TAG, "Deleted ${deletedFiles.size} unreferenced chat files")
        }
    }

    // ---- 发送消息 ----

    fun getInboxFlow(conversationId: Uuid): StateFlow<InboxState> =
        sessionManager.getInboxFlow(conversationId)

    /** 删除收件箱里的一项：用户输入连同只被它引用的附件一起删，通知直接丢弃 */
    fun removeInboxItem(conversationId: Uuid, itemId: Uuid) {
        (sessionManager.get(conversationId)?.inbox?.remove(itemId) as? QueuedMessage)
            ?.let(::cleanupQueuedAttachments)
        dispatchInbox(conversationId)
    }

    fun beginEditQueuedMessage(conversationId: Uuid, messageId: Uuid): QueuedMessage? =
        sessionManager.get(conversationId)?.inbox?.beginEdit(messageId)

    fun finishEditQueuedMessage(
        conversationId: Uuid,
        messageId: Uuid,
        parts: List<UIMessagePart>? = null
    ) {
        sessionManager.get(conversationId)?.inbox?.finishEdit(messageId, parts)
            ?.let(::cleanupQueuedAttachments)
        dispatchInbox(conversationId)
    }

    private fun cleanupQueuedAttachments(previous: QueuedMessage) {
        val candidates = previous.parts.localFileUrls()
        if (candidates.isEmpty()) return
        appScope.launch {
            try {
                // 未打开的会话及未选中的分支也可能引用同一附件。
                val persistedReferences =
                    candidates.filter { conversationRepo.hasFileReference(it) }.toSet()
                // 数据库查询挂起期间队列可能已推进，删除前重新读取内存引用。
                val currentSessions = sessionManager.snapshot()
                val unusedFiles = unreferencedQueuedAttachmentUrls(
                    previous = previous,
                    conversations = currentSessions.map { it.state.value },
                    pendingMessages = currentSessions.flatMap {
                        it.inbox.state.value.messages + listOfNotNull(it.submittingMessage)
                    },
                ) - persistedReferences
                if (unusedFiles.isNotEmpty()) {
                    filesManager.deleteChatFiles(unusedFiles.map { it.toUri() })
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // 无法确认引用时保留文件，避免误删。
                Log.w(TAG, formatExceptionForLog("chat.clean-queued-attachments", e))
            }
        }
    }

    fun resumeInbox(conversationId: Uuid) {
        sessionManager.get(conversationId)?.inbox?.resume()
        dispatchInbox(conversationId)
    }

    fun sendMessage(conversationId: Uuid, content: List<UIMessagePart>, answer: Boolean = true) {
        if (content.isEmptyInputMessage()) return
        val session = sessionManager.getOrCreate(conversationId)
        synchronized(session) {
            // 没有排队的用户输入时，新消息就是用户要继续的意思；等待中的通知跟着这一轮发出
            if (session.inbox.state.value.messages.isEmpty()) session.inbox.resume()
            session.inbox.enqueue(content, answer)
            dispatchInbox(conversationId)
        }
    }

    /** Enqueue immediately; the result belongs to this item even after edits or later turns. */
    fun enqueueVoiceMessage(conversationId: Uuid, text: String): Deferred<String?> {
        val session = sessionManager.getOrCreate(conversationId)
        val reply = CompletableDeferred<String?>()
        synchronized(session) {
            check(text.isNotBlank()) { context.getString(R.string.chat_page_voice_empty) }
            check(!session.inbox.state.value.paused || session.inbox.state.value.messages.isEmpty()) {
                context.getString(R.string.chat_page_voice_resume_queue)
            }
            check(!session.state.value.isAwaitingToolApproval) {
                context.getString(R.string.chat_page_voice_tools_before_resume)
            }
            if (session.inbox.state.value.messages.isEmpty()) session.inbox.resume()
            session.inbox.enqueue(listOf(UIMessagePart.Text(text)), reply = reply)
            dispatchInbox(conversationId)
        }
        return reply
    }

    /**
     * 放入一条运行时通知，例如后台命令结束。
     * 正在生成时这一轮在下一步请求模型前取走；空闲时主动开一轮，不用等用户再发消息。
     */
    fun postNotice(conversationId: Uuid, key: String, notice: UIMessagePart.Notice) {
        sessionManager.getOrCreate(conversationId).inbox.post(key, notice)
        dispatchInbox(conversationId)
    }

    /** 会话空闲时从收件箱开始下一轮：先发用户输入，只剩通知时单独开一轮 */
    private fun dispatchInbox(conversationId: Uuid): Job? {
        val session = sessionManager.get(conversationId) ?: return null
        synchronized(session) {
            if (!session.canStartNextTurn) return null
            return when (val next = session.inbox.takeNext() ?: return null) {
                is InboxTurn.Message -> {
                    session.submittingMessage = next.message
                    sendQueuedMessage(session, next.message)
                }

                InboxTurn.Notices -> sendQueuedNotices(session)
            }
        }
    }

    private fun sendQueuedMessage(session: ConversationSession, queued: QueuedMessage): Job {
        val conversationId = session.id
        // 新消息开始初始化前就清掉旧回复，初始化失败或任务启动前取消也不能留下旧预览。
        session.replyMessageId.value = null
        val job = launchGenerationJob(
            conversationId = conversationId,
            keepAliveInBackground = queued.answer,
        ) {
            try {
                ensureInitialized(session)
                // 新消息会落库；窗口态先补齐，避免 updateConversation delete+insert 丢掉更早节点。
                ensureFullHistory(session)
                finishInterruptedPendingTools(session)

                val assistant = settingsStore.awaitLoaded().getStoredAssistantOf(session.state.value)
                val processedContent = queued.parts.replaceUserRegexes(assistant)

                val previousIds = session.state.value.currentMessages.mapTo(HashSet()) { it.id }
                // 等待中的通知存成用户消息之前的节点：写进回复的话，重新生成时就丢了。
                // 不回复时留在收件箱，这一轮结束后单独开一轮
                val notices = if (queued.answer) session.inbox.takeNotices() else emptyList()
                session.updateSubmittedHistory {
                    it.copy(
                        messageNodes = it.messageNodes +
                            listOfNotNull(notices.takeIf { n -> n.isNotEmpty() }?.toNoticeNode()) +
                            UIMessage(
                                role = MessageRole.USER,
                                parts = processedContent,
                            ).toMessageNode(),
                    )
                }
                session.flush()
                session.submittingMessage = null

                val result = if (queued.answer) runTurn(session) else null

                queued.reply?.completeWith(runCatching {
                    check(result != TurnResult.Failed) { context.getString(R.string.chat_page_voice_generation_failed) }
                    check((result as? TurnResult.Finished)?.reason !is AgentFinishReason.AwaitingApproval) {
                        context.getString(R.string.chat_page_voice_tool_approval)
                    }
                    session.state.value.currentMessages
                        .filter { it.id !in previousIds && it.role == MessageRole.ASSISTANT }
                        .joinToString("\n") { it.toText() }
                })
                // Voice owns playback, including when its observer has already left the page.
                // The ordinary autoplay collector must not read a late voice reply again.
                if (queued.reply == null) _generationDoneFlow.emit(conversationId)
            } catch (e: Exception) {
                queued.reply?.completeExceptionally(e)
                reportFailure(session, e, R.string.error_title_send_message)
            }
        }
        job.invokeOnCompletion { cause ->
            if (cause != null) queued.reply?.completeExceptionally(cause)
            synchronized(session) {
                if (session.submittingMessage?.id == queued.id) session.submittingMessage = null
            }
        }
        session.setJob(job)
        return job
    }

    /** 只有通知在等时开的一轮：通知存成一个 user 节点，模型的回复是它的下一个节点 */
    private fun sendQueuedNotices(session: ConversationSession): Job {
        val conversationId = session.id
        session.replyMessageId.value = null
        val job = launchGenerationJob(conversationId = conversationId) {
            try {
                // 通知来自已经开始过的会话；会话刚被删除时不能重新创建
                session.initialize(
                    load = { loadConversation(conversationId) },
                    create = { throw NotFoundException("Conversation not found") },
                )
                // 加载前不知道是否在等审批；审批后执行完工具，这一轮会自己取走通知
                if (session.state.value.isAwaitingToolApproval) return@launchGenerationJob
                // 通知要追加成节点并落库，窗口态必须先补齐，否则 flush 会丢掉未加载的历史。
                ensureFullHistory(session)
                val notices = session.inbox.takeNotices()
                if (notices.isEmpty()) return@launchGenerationJob
                // 存成 user 节点：重新生成和分支都和普通消息一样
                session.updateSubmittedHistory { it.copy(messageNodes = it.messageNodes + notices.toNoticeNode()) }
                session.flush()
                runTurn(session)
                _generationDoneFlow.emit(conversationId)
            } catch (e: NotFoundException) {
                Log.w(TAG, "sendQueuedNotices: conversation $conversationId not found, dropping notices")
                session.inbox.takeNotices()
            } catch (e: Exception) {
                reportFailure(session, e, R.string.error_title_generation)
            }
        }
        session.setJob(job)
        return job
    }

    private fun List<UIMessagePart.Notice>.toNoticeNode() =
        UIMessage(role = MessageRole.USER, parts = this).toMessageNode()

    // 发送、重新生成和审批失败时报告错误并暂停队列，排队的消息等用户处理完再继续
    private fun reportFailure(session: ConversationSession, error: Exception, @StringRes title: Int) {
        if (error is CancellationException) throw error
        session.inbox.pause()
        Log.e(TAG, formatExceptionForLog("chat.operation", error))
        addError(error, session.id, title = context.getString(title))
    }

    // ---- 重新生成消息 ----

    /** 重新生成用户消息时去掉它之后的节点再回复；重新生成助手消息时在它的节点上新开一个分支 */
    fun regenerateAtMessage(conversationId: Uuid, messageId: Uuid) {
        val session = sessionManager.getOrCreate(conversationId)
        synchronized(session) {
            val previousJob = session.getJob()
            val job = launchGenerationJob(conversationId = conversationId) {
                try {
                    previousJob?.join()
                    session.replyMessageId.value = null
                    ensureInitialized(session)
                    ensureFullHistory(session)
                    regenerateLocked(session, messageId)
                    _generationDoneFlow.emit(conversationId)
                } catch (e: Exception) {
                    reportFailure(session, e, R.string.error_title_regenerate_message)
                }
            }

            session.setJob(job)
        }
    }

    /** 只续写当前末尾的失败候选；不把无效的局部重试转成整条重新生成。 */
    fun retryFailedStep(conversationId: Uuid, messageId: Uuid) {
        val session = sessionManager.getOrCreate(conversationId)
        session.tryStartJobWhenIdle {
            launchGenerationJob(conversationId = conversationId) {
                try {
                    ensureInitialized(session)
                    ensureFullHistory(session)
                    val result = runTurn(session, resumeFailedMessageId = messageId)
                    if (result != TurnResult.ObsoleteRetry) _generationDoneFlow.emit(conversationId)
                } catch (e: Exception) {
                    reportFailure(session, e, R.string.error_title_regenerate_message)
                }
            }
        }
    }

    /** [regenerateAtMessage] 的同步体：调用方已经初始化会话并等过上一轮任务 */
    private suspend fun regenerateLocked(session: ConversationSession, messageId: Uuid) {
        val node = session.state.value.getMessageNodeByMessageId(messageId) ?: return
        if (node.role == MessageRole.USER) {
            session.tryUpdate { conversation ->
                val index = conversation.messageNodes.indexOfFirst { it.id == node.id }
                // 查找之后这条消息被删掉了
                if (index == -1) return@tryUpdate null
                conversation.copy(messageNodes = conversation.messageNodes.take(index + 1))
            } ?: return
            session.flush()
            runTurn(session)
        } else {
            runTurn(session, regenerateNodeId = node.id)
        }
    }

    // ---- 处理工具调用审批 ----

    fun handleToolApproval(
        conversationId: Uuid,
        toolCallId: String,
        approved: Boolean,
        reason: String = "",
        answer: String? = null,
    ) {
        val session = sessionManager.getOrCreate(conversationId)
        synchronized(session) {
            val previousJob = session.getJob()

            val hasOtherPendingTools = session.state.value.currentMessages.any { message ->
                message.getTools().any { it.isPending && it.toolCallId != toolCallId }
            }

            val job = launchGenerationJob(
                conversationId = conversationId,
                keepAliveInBackground = !hasOtherPendingTools,
            ) {
                try {
                    afterPreviousGeneration(previousJob) {
                        ensureInitialized(session)
                        ensureFullHistory(session)
                        val newApprovalState = when {
                            answer != null -> ToolApprovalState.Answered(answer)
                            approved -> ToolApprovalState.Approved
                            else -> ToolApprovalState.Denied(reason)
                        }

                        val updated = session.tryUpdate { it.withToolApproval(toolCallId, newApprovalState) }
                            ?: return@afterPreviousGeneration
                        session.flush()

                        // Only continue generation when all pending tools are handled
                        if (!updated.isAwaitingToolApproval) {
                            runTurn(session)
                        }

                        _generationDoneFlow.emit(conversationId)
                    }
                } catch (e: Exception) {
                    reportFailure(session, e, R.string.error_title_tool_approval)
                }
            }

            session.setJob(job, cancelPrevious = false)
        }
    }

    // ---- 生成回复 ----

    /**
     * 生成一轮回复：请求模型、执行工具，直到模型不再调用工具、有工具需要审批或达到步数上限。
     *
     * 默认接着当前分支的末尾回复；[regenerateNodeId] 不为空时只发送这个节点之前的消息，回复作为它的新分支。
     * 发送的最后一条是助手消息时从它继续（比如审批之后），回复写回那条消息。
     * 开了自动压缩时，工具执行完发现上下文占用达到阈值就在这里压缩，之后的步骤写进检查点后面新的一条回复。
     * 失败时报告错误、暂停消息队列并返回 [TurnResult.Failed]；取消时直接抛出。
     */
    private suspend fun runTurn(
        session: ConversationSession,
        regenerateNodeId: Uuid? = null,
        resumeFailedMessageId: Uuid? = null,
    ): TurnResult {
        val conversationId = session.id
        // 先清理上一轮状态；确定历史后，仅为真正的续写恢复消息 ID。
        session.replyMessageId.value = null
        // 生成开始前失败时通知只用来取消 Live Update，用不到发送者名称
        var senderName = ""
        var senderAvatar: me.rerere.rikkahub.data.model.Avatar? = null
        try {
            val settings = settingsStore.awaitLoaded()
            // 清掉上一轮的建议；没法继续执行的工具调用发给模型会被拒绝，先去掉。
            // 重新生成时只清理要发给模型的节点，被重新生成的节点保持原样，旧回复留作分支
            val job = currentCoroutineContext()[Job]
            fun prepare(latest: Conversation): Conversation? {
                val ready = if (resumeFailedMessageId == null) {
                    latest
                } else {
                    if (job == null || !job.isActive || session.getJob() !== job) return null
                    latest.resumeFailedStep(resumeFailedMessageId) ?: return null
                }
                val untilNode = regenerateNodeId
                    ?.let { nodeId -> latest.messageNodes.indexOfFirst { it.id == nodeId } }
                    ?.takeIf { it != -1 }
                    ?: latest.messageNodes.size
                return ready.copy(chatSuggestions = emptyList()).withoutUnresumableToolCalls(untilNode)
            }
            val conversation = if (resumeFailedMessageId == null) {
                session.update { checkNotNull(prepare(it)) }
            } else {
                // 上下文创建可能挂起；先对快照规划，不能先丢弃原消息上的内容。
                prepare(session.state.value) ?: return TurnResult.ObsoleteRetry
            }

            var target = replyTargetOf(conversation, regenerateNodeId)
            // AgentLoop 续写会保留原消息字段，成功结束前不能提前清掉失败标记。
            val interruptedTarget = target.history.lastOrNull()
                ?.takeIf { it.role == MessageRole.ASSISTANT && it.interrupted }
                ?.let { target.nodeId to it.id }
            // 接着上一条助手消息写时就是它，否则等第一次输出。要在 createContext 之前换掉，
            // 它会挂起也可能失败，期间或失败后不能还指着上一轮的回复
            session.replyMessageId.value = target.continuedMessageId
            // 中途压缩把检查点插在回复之后；重新生成较早的消息时后面还有别的节点，不压缩
            val canCompress = regenerateNodeId == null || conversation.messageNodes.lastOrNull()?.id == regenerateNodeId

            val turn = requestFactory.createContext(settings, conversation)
            if (resumeFailedMessageId != null) {
                // 挂起后在同一个更新锁内重新校验任务、当前分支和历史，再应用计划。
                session.tryUpdate { latest -> prepare(latest)?.takeIf { it == conversation } }
                    ?: return TurnResult.ObsoleteRetry
            }
            senderName = if (turn.assistant.useAssistantAvatar) {
                turn.assistant.name.ifEmpty { context.getString(R.string.assistant_page_default_assistant) }
            } else {
                turn.model.displayName
            }
            senderAvatar = turn.assistant.avatar.takeIf { turn.assistant.useAssistantAvatar }
            warnIfToolsUnavailable(turn, conversationId)

            var finishReason: AgentFinishReason? = null
            // 上一段是压缩后新开的；摘要加系统提示词本身就超过阈值时再压也没用，这一轮不再压缩
            var afterCompression = false
            var compressionUseless = false
            var lastCheckpoint = TimeSource.Monotonic.markNow()
            // 整轮墙钟时间只用于生成速度，不参与任何业务判断
            val turnStart = TimeSource.Monotonic.markNow()
            try {
                while (true) {
                    val replyNodeId = target.nodeId
                    val freshReply = afterCompression
                    val (request, hooks) = requestFactory.createAgent(
                        turn = turn,
                        messages = target.history,
                        processingStatus = session.processingStatus,
                        takePendingParts = session.inbox::takeNotices,
                        pauseAfterTools = pause@{ message ->
                            if (!canCompress || compressionUseless) return@pause false
                            // 同一条回复只试一次，压缩失败后接着它写时不再重试
                            if (message.id == session.autoCompressedReplyId) return@pause false
                            if (!reachesAutoCompressThreshold(turn.model, message.contextTokens())) return@pause false
                            if (freshReply && (message.stepCount ?: 0) <= 1) {
                                compressionUseless = true
                                return@pause false
                            }
                            true
                        },
                        // 副作用工具动手前先落盘：进程被杀后下一次运行能看出「已经开始过」，
                        // 不会把同一次写文件 / 点击 / 远端调用重跑一遍。
                        onToolExecutionStarted = { saveTurnCheckpoint(session) },
                    )
                    finishReason = null
                    runAgent(request, hooks).flowOn(Dispatchers.IO).collect { event ->
                        when (event) {
                            is AgentEvent.MessageUpdated -> {
                                // 生成过程中只有网络重试的提示会留着，收到新内容说明重试已经成功
                                session.processingStatus.value = null
                                session.update { it.upsertMessage(replyNodeId, event.message) }
                                session.replyMessageId.value = event.message.id
                                // 通知等边缘副作用由 ChatNotificationManager 消费；
                                // tryEmit 不挂起，事件丢失只影响单次通知更新，不能反压生成链
                                appEventBus.tryEmit(
                                    AppEvent.ChatGenerationUpdate(
                                        conversationId,
                                        event.message,
                                        senderName,
                                        senderAvatar
                                    )
                                )
                                // 平时等这一轮结束才落库，中途进程崩溃或被杀时整轮的操作都没了。
                                // 工具执行完是完整的一步，只在这里存，不会把生成到一半的内容写进库。
                                // 限频是因为落库会重写会话的全部节点
                                if (event.message.endsWithExecutedTool() &&
                                    lastCheckpoint.elapsedNow() >= TurnCheckpointInterval
                                ) {
                                    lastCheckpoint = TimeSource.Monotonic.markNow()
                                    saveTurnCheckpoint(session)
                                }
                            }

                            is AgentEvent.FirstToken -> {
                                DiagnosticsChatMetrics.recordFirstToken(event.latencyMs)
                            }

                            is AgentEvent.ToolExecuted -> {
                                DiagnosticsChatMetrics.recordToolExecuted(event.success)
                            }

                            is AgentEvent.Retrying -> {
                                logRetry(event.attempt)
                                session.processingStatus.value = retryStatus(event.attempt)
                            }

                            is AgentEvent.Failover -> {
                                // 只切一次；失败的那次请求没有计费，成功后的用量记在备用模型上。
                                Log.w(
                                    TAG,
                                    "runTurn: failover ${event.fromModelId} -> ${event.toModelId}",
                                    event.cause,
                                )
                                session.processingStatus.value =
                                    context.getString(R.string.chat_generation_failover_status, event.toModelName)
                            }

                            is AgentEvent.Finished -> {
                                Log.i(TAG, "runTurn: finished (${event.reason})")
                                finishReason = event.reason
                                // #638：输出 Token / 整轮耗时，只在本轮结束时记一次；用量缺失时不上报。
                                DiagnosticsChatMetrics.recordGenerationSpeed(
                                    outputTokens = event.message.usage?.completionTokens?.toLong() ?: 0L,
                                    elapsedMs = turnStart.elapsedNow().inWholeMilliseconds,
                                )
                            }
                        }
                    }
                    if (finishReason != AgentFinishReason.Paused) break

                    afterCompression = compressMidTurn(session)
                    // 压缩成功：检查点在末尾，新开一条回复；失败：接着刚才那条回复写
                    target = replyTargetOf(session.state.value, regenerateNodeId = null)
                    session.replyMessageId.value = target.continuedMessageId
                }
                if (finishReason == AgentFinishReason.Completed && interruptedTarget != null) {
                    val (nodeId, messageId) = interruptedTarget
                    session.tryUpdate { it.clearFailedStepInterruption(nodeId, messageId) }
                }
            } finally {
                withContext(NonCancellable) {
                    session.processingStatus.value = null
                    // 可能被取消了，或者意外结束，兜底保存
                    val finished = session.finishGeneration()
                    // 生成结束：取消 Live Update 通知，后台时发送完成通知
                    appEventBus.emit(
                        AppEvent.ChatGenerationEnded(
                            conversationId = conversationId,
                            senderName = senderName,
                            // 取消/失败不发完成通知；只有真正结束且有内容才提示
                            contentPreview = if (finishReason == null) {
                                null
                            } else {
                                finished.currentMessages
                                    .lastOrNull()?.toText()?.replace(Regex("\\s+"), " ")?.trim()
                                    ?.take(120)?.takeIf { it.isNotBlank() }
                            },
                            senderAvatar = senderAvatar,
                        )
                    )
                }
            }

            val reason = checkNotNull(finishReason)
            // 等待审批时这一轮还没结束，标题、建议和记忆整理等审批之后再做
            if (reason !is AgentFinishReason.AwaitingApproval) {
                sessionManager.launchWithSession(conversationId) { generateTitle(conversationId) }
                sessionManager.launchWithSession(conversationId) { generateSuggestion(conversationId) }
                if (turn.assistant.enableMemory) memoryConsolidationScheduler.onTurnFinished(session.state.value)
            }
            return TurnResult.Finished(reason)
        } catch (e: CancellationException) {
            appEventBus.tryEmit(AppEvent.ChatGenerationEnded(conversationId, senderName, null, senderAvatar))
            throw e
        } catch (e: InvalidMcpServerNamesException) {
            markReplyInterrupted(session)
            session.inbox.pause()
            addError(
                error = IllegalStateException(
                    context.getString(R.string.error_mcp_invalid_server_name, e.names.joinToString(", "))
                ),
                conversationId = conversationId,
            )
            return TurnResult.Failed
        } catch (e: EmptyModelReplyException) {
            // 只回思考、正文为空：明确告诉用户这次回复没出来，错误节点上可以直接重试
            markReplyInterrupted(session)
            appEventBus.tryEmit(AppEvent.ChatGenerationEnded(conversationId, senderName, null, senderAvatar))
            session.inbox.pause()
            addError(
                IllegalStateException(context.getString(R.string.error_empty_model_reply), e),
                conversationId,
                title = context.getString(R.string.error_title_generation),
            )
            Logging.log(TAG, formatExceptionForLog("chat.generate.empty-reply", e))
            return TurnResult.Failed
        } catch (e: Exception) {
            // #638：只记错误码与次数，异常原文仍只走本机日志。
            DiagnosticsChatMetrics.recordApiFailure(e)
            // 兜底取消 Live Update 通知（生成开始前失败时上面的 finally 不会执行）
            markReplyInterrupted(session)
            appEventBus.tryEmit(AppEvent.ChatGenerationEnded(conversationId, senderName, null, senderAvatar))
            session.inbox.pause()
            addError(e, conversationId, title = context.getString(R.string.error_title_generation))
            Logging.log(TAG, formatExceptionForLog("chat.generate", e))
            return TurnResult.Failed
        } catch (e: OutOfMemoryError) {
            DiagnosticsChatMetrics.recordApiFailure(e)
            markReplyInterrupted(session)
            // 组装请求体时一次性分配上百 MB（多张大图的 base64）会 OOM。它不是 Exception，
            // 上面的 catch 接不住，不处理就只会落到 AppScope 打日志，界面看不到任何错误。
            // 抛出后那块大分配已随栈展开释放，进程可以继续运行，这一轮当作失败结束
            appEventBus.tryEmit(AppEvent.ChatGenerationEnded(conversationId, senderName, null, senderAvatar))
            session.inbox.pause()
            Logging.log(TAG, formatExceptionForLog("chat.generate.out-of-memory", e))
            addError(
                IllegalStateException(context.getString(R.string.error_message_image_too_large), e),
                conversationId,
                title = context.getString(R.string.error_title_generation),
            )
            return TurnResult.Failed
        }
    }

    /**
     * 给失败时停在半截的助手消息打标记，界面据此提供「从失败步骤继续」。
     *
     * 只标当前正在生成的这条；生成开始前就失败（还没有回复消息）时没有可标的目标。
     */
    private suspend fun markReplyInterrupted(session: ConversationSession) {
        val messageId = session.replyMessageId.value ?: return
        withContext(NonCancellable) {
            session.tryUpdate { conversation ->
                val node = conversation.messageNodes.firstOrNull { node ->
                    node.messages.any { it.id == messageId }
                } ?: return@tryUpdate null
                if (node.currentMessage.id != messageId || node.currentMessage.interrupted) {
                    return@tryUpdate null
                }
                conversation.upsertMessage(node.id, node.currentMessage.copy(interrupted = true))
            }?.let {
                // 标记要落库，进程被杀后仍能给出「从失败步骤继续」；失败只影响下次启动的入口，不影响本轮
                runCatching { session.flush() }
                    .onFailure { error -> Log.w(TAG, formatExceptionForLog("chat.mark-interrupted", error)) }
            }
        }
    }

    // 中途落库只是多一层保险，失败了不影响这一轮继续，结束时还会再存一次
    private suspend fun saveTurnCheckpoint(session: ConversationSession) {
        try {
            session.flush()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, formatExceptionForLog("chat.checkpoint", e))
        }
    }

    // Direct providers display a warning only when configured tools are unsupported.
    private fun warnIfToolsUnavailable(turn: ChatTurnContext, conversationId: Uuid) {
        if (ModelAbility.TOOL in turn.model.abilities) return
        if (shouldUseExternalWebSearch(turn.assistant, turn.model) ||
            mcpManager.getAllAvailableTools(turn.assistant).isNotEmpty()
        ) {
            addError(
                IllegalStateException(context.getString(R.string.tools_warning)),
                conversationId,
                title = context.getString(R.string.error_title_tool_unavailable)
            )
        }
    }

    private fun logRetry(attempt: RetryAttempt) {
        Log.w(
            TAG,
            "Retry ${attempt.retry}/${attempt.maxRetries} after ${attempt.delay}: " +
                formatExceptionForLog("chat.provider-retry", attempt.cause),
        )
    }

    private fun retryStatus(attempt: RetryAttempt): String {
        // HTTP 状态码优先于异常类型：429/5xx 是服务端的事，说成"网断了"只会让人去切 WiFi
        val status = attempt.cause.httpStatus()
        val reason = when {
            status == 429 -> R.string.chat_generation_network_throttled
            status != null && status in 500..599 -> R.string.chat_generation_network_server_error
            else -> when (attempt.cause) {
                is UnknownHostException -> R.string.chat_generation_network_unknown_host
                is SocketTimeoutException -> R.string.chat_generation_network_timeout
                is ConnectException, is NoRouteToHostException -> R.string.chat_generation_network_unreachable
                else -> R.string.chat_generation_network_disconnected
            }
        }
        return context.getString(
            R.string.chat_generation_network_retrying,
            context.getString(reason),
            attempt.retry,
            attempt.maxRetries,
        )
    }

    private suspend fun finishInterruptedPendingTools(session: ConversationSession) {
        ensureInitialized(session)
        ensureFullHistory(session)
        session.tryUpdate { it.cancelInterruptedTools() }
        session.flush()
    }

    // ---- 每日一句 ----

    /** 每日一句的调用结果；界面据此决定显示短句、普通问候还是配置提示。 */
    enum class DailyQuoteOutcome { DISABLED, NEEDS_MODEL, CACHED, UPDATED, FAILED, THROTTLED }

    private val dailyQuoteMutex = Mutex()

    /**
     * 生成/刷新抽屉短句。
     *
     * - 只在开关打开时工作；没有可用模型时不发任何请求，并把 `model_missing` 写进设置；
     * - 同一时段已有文案且不是强制刷新时直接命中缓存，重启、重开抽屉都不会重复计费；
     * - 上一次失败后 [DAILY_QUOTE_RETRY_BACKOFF_MS] 内不再自动重试，手动刷新（`force`）不受限制，
     *   避免「打开一次抽屉就再发一次请求」；
     * - 生成走 [DailyQuoteGeneration]：最多两次，只在命中近重复或只剩半句时才重来一次，
     *   通过的句子同时写进 [Settings.dailyQuoteHistory] 供后续去重；
     * - 并发调用被 [dailyQuoteMutex] 串行化，后到的一次在锁内重新检查时段，不会重复请求；
     * - 失败保留上一句，只更新脱敏后的错误码，不阻塞聊天与启动。
     */
    suspend fun refreshDailyQuote(force: Boolean = false): DailyQuoteOutcome = withContext(Dispatchers.IO) {
        val initial = settingsStore.awaitLoaded()
        if (!initial.dailyQuoteEnabled) return@withContext DailyQuoteOutcome.DISABLED
        val slot = DailyQuoteSlots.slotKey(Instant.now())
        if (!force && initial.dailyQuoteSlot == slot && initial.dailyQuoteText.isNotBlank()) {
            return@withContext DailyQuoteOutcome.CACHED
        }
        if (!force && isDailyQuoteRetryTooSoon(initial)) {
            return@withContext DailyQuoteOutcome.THROTTLED
        }
        dailyQuoteMutex.withLock {
            val current = settingsStore.awaitLoaded()
            if (!current.dailyQuoteEnabled) return@withLock DailyQuoteOutcome.DISABLED
            val nowSlot = DailyQuoteSlots.slotKey(Instant.now())
            if (!force && current.dailyQuoteSlot == nowSlot && current.dailyQuoteText.isNotBlank()) {
                return@withLock DailyQuoteOutcome.CACHED
            }
            if (!force && isDailyQuoteRetryTooSoon(current)) {
                return@withLock DailyQuoteOutcome.THROTTLED
            }
            val modelId = current.dailyQuoteModelId ?: current.fastModelId
            if (current.findModelById(modelId) == null) {
                recordDailyQuoteFailure("model_missing")
                return@withLock DailyQuoteOutcome.NEEDS_MODEL
            }
            val attemptAt = System.currentTimeMillis()
            settingsStore.update { it.copy(dailyQuoteAttemptAt = attemptAt) }
            // 用当前句之外的历史判重：当前句属于「上一次展示」，也要避开。
            val history = current.dailyQuoteHistory.filter { it.isNotBlank() }
            val result = try {
                DailyQuoteGeneration.generateAcceptedQuote(history) { avoid, retryFor ->
                    metaGenerator.generateDailyQuote(current, modelId, avoid, retryFor)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.w(TAG, formatExceptionForLog("daily.quote", error))
                recordDailyQuoteFailure(dailyQuoteErrorCode(error))
                return@withLock DailyQuoteOutcome.FAILED
            }
            val text = result.text
            if (text == null) {
                // 两次都被判为与历史重复：宁可继续显示上一句，也不硬塞一句几乎相同的话。
                Log.w(TAG, "daily.quote rejected duplicates attempts=${result.attempts}")
                recordDailyQuoteFailure("duplicate")
                return@withLock DailyQuoteOutcome.FAILED
            }
            settingsStore.update { latest ->
                if (!latest.dailyQuoteEnabled) latest else latest.copy(
                    dailyQuoteText = text,
                    dailyQuoteSlot = nowSlot,
                    dailyQuoteUpdatedAt = System.currentTimeMillis(),
                    dailyQuoteError = "",
                    dailyQuoteHistory = DailyQuoteDedup.record(history, text),
                )
            }
            DailyQuoteOutcome.UPDATED
        }
    }

    /** 失败后的静默期：只有「有错误码且距上次尝试不足冷却时长」才算太频繁。 */
    private fun isDailyQuoteRetryTooSoon(settings: Settings): Boolean {
        if (settings.dailyQuoteError.isBlank()) return false
        val last = settings.dailyQuoteAttemptAt
        if (last <= 0L) return false
        return System.currentTimeMillis() - last < DAILY_QUOTE_RETRY_BACKOFF_MS
    }

    private suspend fun recordDailyQuoteFailure(code: String) {
        settingsStore.update { it.copy(dailyQuoteError = code) }
    }

    /** 只落脱敏后的分类码，绝不把服务商地址、Key 或原始异常写进设置与日志。 */
    private fun dailyQuoteErrorCode(error: Throwable): String {
        val name = error::class.java.simpleName.lowercase()
        return when {
            name.contains("timeout") -> "timeout"
            name.contains("unknownhost") || name.contains("connect") -> "network"
            error.message?.contains("daily_quote_model_missing") == true -> "model_missing"
            error.message?.contains("daily_quote_provider_missing") == true -> "provider_missing"
            error.message?.contains("daily_quote_empty") == true -> "empty"
            else -> "request_failed"
        }
    }

    // ---- 生成标题 ----

    suspend fun generateTitle(
        conversationId: Uuid,
        force: Boolean = false
    ): Unit = withContext(Dispatchers.IO) {
        withLoadedSession<Unit>(conversationId) { session ->
            val (incarnation, titleRevision, conversation) = synchronized(session) {
                Triple(session.incarnation, session.titleRevision, session.state.value)
            }
            if (!force && conversation.title.isNotBlank()) return@withLoadedSession

            val settings = settingsStore.awaitLoaded()
            // 关掉自动生成后只跳过对话结束时的自动调用，手动重新生成照常执行
            if (!force && !settings.enableAutoTitle) return@withLoadedSession

            runCatchingCancellable {
                val title = metaGenerator.generateTitle(settings, conversation)
                // 只写标题这一列：这时可能已经在生成下一轮，不能把还没生成完的内容一起落库。
                // 生成期间会话被删除的话不写入
                session.updateMetadata(
                    transform = { it.copy(title = title) },
                    persist = { conversationRepo.updateTitle(conversationId, title) },
                    expectedIncarnation = incarnation,
                    expectedTitleRevision = titleRevision,
                )
            }.onFailure {
                Log.w(TAG, formatExceptionForLog("chat.title", it))
                addError(
                    error = it,
                    conversationId = conversationId,
                    title = context.getString(R.string.error_title_generate_title),
                    solution = ChatErrorSolution.CheckFastModelSettings,
                )
            }
        }
    }

    // ---- 生成建议 ----

    private suspend fun generateSuggestion(conversationId: Uuid): Unit = withContext(Dispatchers.IO) {
        sessionManager.withSession<Unit>(conversationId) { session ->
            runCatchingCancellable {
                val settings = settingsStore.awaitLoaded()
                if (!settings.enableSuggestion) return@runCatchingCancellable

                // 上一轮的建议在这一轮开始时已经清掉了
                ensureInitialized(session)
                val incarnation = session.incarnation
                val suggestions = metaGenerator.generateSuggestions(settings, session.state.value)
                    ?: return@runCatchingCancellable

                // 只写建议这一列，理由同标题
                session.updateMetadata(
                    transform = { it.copy(chatSuggestions = suggestions) },
                    persist = { conversationRepo.updateChatSuggestions(conversationId, suggestions) },
                    expectedIncarnation = incarnation,
                )
            }.onFailure {
                Log.w(TAG, formatExceptionForLog("chat.suggestion", it))
            }
        }
    }

    // ---- 压缩对话历史 ----

    /**
     * 启动后台压缩，不等待摘要完成。任务属于会话而不是弹窗或 ViewModel，离开页面不取消它。
     * 启动失败由调用方报告；启动后的失败归属此会话，停止生成仍可取消压缩。
     *
     * [keepRecentMessages] 为 0 时压缩全部消息，请求和上一轮对话前缀一致，缓存命中最好；
     * 大于 0 时最近的这些消息不参与压缩、留在检查点之后，对话已经超出模型上下文、整段发不出去时用来缩小压缩请求。
     */
    suspend fun compressConversation(
        conversationId: Uuid,
        additionalPrompt: String,
        keepRecentMessages: Int = 0,
    ): Result<Unit> = runCatchingCancellable {
        withLoadedSession<Unit>(conversationId) { session ->
            ensureFullHistory(session)
            synchronized(session) {
                // 生成中的回复还没写完，压缩不到它，检查点也不能插到它前面。
                // 等审批时允许压缩：保留区可以把待审批的工具留在检查点之后
                check(session.getJob() == null) { context.getString(R.string.chat_page_compress_blocked_generating) }
                launchCompressionJob(
                    session = session,
                    additionalPrompt = additionalPrompt,
                    keepRecentMessages = keepRecentMessages,
                    clearSuggestions = true,
                ) { result ->
                    // 任务已交给 AppScope/会话任务槽，弹窗关闭不再持有或取消这个 Job。
                    // 停止生成导致的 CancellationException 由 addError 忽略。
                    result.onFailure { error ->
                        addError(
                            error,
                            session.id,
                            title = context.getString(R.string.error_title_compress_conversation)
                        )
                    }
                }
            }
        }
    }

    /**
     * 回复结束后上下文占用达到设置的比例时开一个任务自动压缩，返回这个任务；不需要压缩时返回 null。
     * 上一轮失败或被停止时队列是暂停的，这时不压缩，等用户恢复队列、下一轮结束后再看。
     */
    private fun launchAutoCompressIfNeeded(session: ConversationSession): Job? {
        synchronized(session) {
            val settings = settingsStore.settingsFlow.value
            if (!settings.enableAutoCompress || !session.isInitialized) return null
            if (!session.canStartNextTurn || session.inbox.state.value.paused) return null
            val conversation = session.state.value
            val reply = conversation.currentMessages.lastOrNull { it.role == MessageRole.ASSISTANT } ?: return null
            if (reply.id == session.autoCompressedReplyId) return null
            // 已经压缩过的话检查点在回复之后，这里取到的是 null
            val model = settings.getChatModelOf(conversation) ?: return null
            if (!reachesAutoCompressThreshold(model, conversation.lastContextTokens())) return null

            session.autoCompressedReplyId = reply.id
            return launchCompressionJob(
                session = session,
                additionalPrompt = "",
                keepRecentMessages = 0,
                // 建议是这一轮刚生成的，自动压缩不清掉
                clearSuggestions = false,
            ) { result ->
                result.onFailure { e ->
                    if (e is CancellationException) return@onFailure
                    Log.w(TAG, formatExceptionForLog("chat.auto-compress", e))
                    // 这一轮的回复已经完成，压缩失败不暂停队列；取消时 addError 会忽略
                    addError(e, session.id, title = context.getString(R.string.error_title_auto_compress))
                }
            }
        }
    }

    /**
     * 开一个压缩任务占住任务槽，调用方须持有会话锁并确认槽是空的。
     *
     * 和生成共用任务槽：期间界面显示加载中，新消息照常排队、压缩完再发，停止生成能取消它，
     * 重新生成会取消它，审批会排在它后面。[onResult] 恰好调用一次，取消时收到 CancellationException。
     * 失败只交给 [onResult]，任务本身正常结束，免得被当成生成失败暂停收件箱。
     */
    private fun launchCompressionJob(
        session: ConversationSession,
        additionalPrompt: String,
        keepRecentMessages: Int,
        clearSuggestions: Boolean,
        onResult: (Result<Unit>) -> Unit,
    ): Job {
        // 成功回调之后、任务结束之前被取消的话完成回调还会再报一次取消，只认第一次
        val delivered = AtomicBoolean(false)
        val deliver = { result: Result<Unit> -> if (delivered.compareAndSet(false, true)) onResult(result) }
        val job = launchGenerationJob(conversationId = session.id, activity = SessionActivity.Compressing) {
            session.processingStatus.value = context.getString(R.string.chat_page_compressing)
            try {
                insertCompressionCheckpoint(session, additionalPrompt, keepRecentMessages, clearSuggestions)
                deliver(Result.success(Unit))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                deliver(Result.failure(e))
            } finally {
                session.processingStatus.value = null
            }
        }
        // 包括任务还没进入函数体就被取消的情况
        job.invokeOnCompletion { cause -> if (cause != null) deliver(Result.failure(cause)) }
        session.setJob(job, activity = SessionActivity.Compressing)
        return job
    }

    private fun reachesAutoCompressThreshold(model: Model, contextTokens: Int?): Boolean {
        val settings = settingsStore.settingsFlow.value
        if (!settings.enableAutoCompress || contextTokens == null || model.contextLength <= 0) return false
        return contextTokens >= model.contextLength * settings.autoCompressThreshold
    }

    /**
     * 一轮回复的中途压缩上下文：这时回复里的工具都已经执行完，把到它为止的全部消息压成检查点。
     * 在生成任务里直接做，任务槽和前台服务一直占着，停止生成同样能取消。
     *
     * @return 是否压缩成功；失败时报告错误，这一轮照常继续
     */
    private suspend fun compressMidTurn(session: ConversationSession): Boolean {
        val reply = session.state.value.currentMessages.lastOrNull { it.role == MessageRole.ASSISTANT }
        session.autoCompressedReplyId = reply?.id
        // 压缩前把已经生成的内容存下来
        session.finishGeneration()
        session.setActivity(SessionActivity.Compressing)
        session.processingStatus.value = context.getString(R.string.chat_page_compressing)
        return try {
            insertCompressionCheckpoint(
                session = session,
                additionalPrompt = "",
                keepRecentMessages = 0,
                clearSuggestions = false,
                midTurn = true,
            )
            true
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, formatExceptionForLog("chat.mid-turn-compress", e))
            addError(e, session.id, title = context.getString(R.string.error_title_auto_compress))
            false
        } finally {
            session.processingStatus.value = null
            // 被取消时任务槽可能已经换成别的任务，不能改它的状态
            if (currentCoroutineContext().isActive) session.setActivity(SessionActivity.Generating)
        }
    }

    /**
     * 把上一个检查点之后、最近 [keepRecentMessages] 条之前的消息压缩成摘要检查点。
     * 只在占着任务槽的任务里调用：期间别的生成开始时会先取消它，提交时不用再检查是否在生成。
     */
    private suspend fun insertCompressionCheckpoint(
        session: ConversationSession,
        additionalPrompt: String,
        keepRecentMessages: Int,
        clearSuggestions: Boolean,
        midTurn: Boolean = false,
    ) {
        val (incarnation, conversation) = synchronized(session) {
            session.incarnation to session.state.value
        }
        val nodes = conversation.messageNodes
        val checkpointIndex = nodes.indexOfLast { it.currentMessage.isContextCheckpoint }
        // 压缩范围是 (checkpointIndex, endIndex)，之后的节点原样保留
        val endIndex = nodes.size - keepRecentMessages.coerceAtLeast(0)
        // 上一个检查点之后没有可压缩的消息
        if (endIndex <= checkpointIndex + 1) {
            throw IllegalStateException(
                context.getString(
                    if (keepRecentMessages > 0) {
                        R.string.chat_page_compress_not_enough_messages
                    } else {
                        R.string.chat_page_compress_nothing_to_compress
                    }
                )
            )
        }
        // 未完成的工具调用没有结果，请求会被服务端拒绝；压到检查点之前也再不会执行。
        // 保留区里的不发给压缩请求，压缩后照常留在检查点之后，不用检查
        check(nodes.subList(checkpointIndex + 1, endIndex).none { node ->
            node.currentMessage.getTools().any { it.isPending || it.canResumeExecution }
        }) { context.getString(R.string.chat_page_compress_handle_pending_tools) }

        // 必须和对话用同一个模型、同一套请求组装，才能命中提示词缓存
        val turn = requestFactory.createContext(settingsStore.awaitLoaded(), conversation)
        val summary = requestFactory.generateCompressionSummary(
            turn = turn,
            messages = conversation.currentMessages.take(endIndex),
            compressPrompt = buildCompressPrompt(
                additionalPrompt = additionalPrompt,
                locale = Locale.getDefault().displayName,
                midTurn = midTurn,
            ),
        )

        // 原消息原样保留，摘要插在压缩范围的最后一条消息之后。摘要生成期间对话可能已变化，
        // 因此按节点定位插入到最新状态。
        session.update { latest ->
            check(session.incarnation == incarnation && latest.hasSameCompressionInput(conversation, endIndex)) {
                context.getString(R.string.chat_page_compress_conversation_changed)
            }
            val updated = latest.insertContextCheckpoint(
                afterNodeId = nodes[endIndex - 1].id,
                summary = summary,
            ) ?: throw IllegalStateException(
                context.getString(R.string.chat_page_compress_conversation_changed)
            )
            if (clearSuggestions) updated.copy(chatSuggestions = emptyList()) else updated
        }
        session.flush()
    }

    // ---- 聊天页配置 ----

    /**
     * 聊天页对助手的修改：会话持有的字段只改当前会话，其余写回助手设置。
     *
     * @param update 接收会话视角下的助手，返回修改后的助手
     */
    suspend fun updateChatAssistant(conversationId: Uuid, update: (Assistant) -> Assistant) {
        withLoadedSession(conversationId) { session ->
            val settings = settingsStore.awaitLoaded()
            val conversation = session.state.value
            val stored = settings.getStoredAssistantOf(conversation)
            val before = settings.getAssistantOf(conversation)
            val updated = update(before)
            val assistant = updated.withoutConversationFields(conversation, stored)
            session.updateMetadata(
                transform = { it.withAssistantUpdate(updated, settings) },
                persist = conversationRepo::updateConversationConfig,
            )
            if (assistant != stored) {
                settingsStore.update { latest ->
                    latest.copy(assistants = latest.assistants.map {
                        if (it.id ==
                            assistant.id) {
                            assistant.mergeUnchangedChatSearchDefault(before, updated, it)
                        } else {
                            it
                        }
                    })
                }
            }
        }
    }

    /**
     * 切换搜索方式，传 null 的一项保持不变。
     * LOCAL/OFF同时记作所属助手的新会话默认，不改共享模型；已绑定会话仍只更新自己的Config。
     * 显式开启模型内置搜索保留原草稿生命周期，开始后只改当前会话。
     */
    suspend fun updateChatSearch(
        conversationId: Uuid,
        enableWebSearch: Boolean? = null,
        builtInSearch: Boolean? = null,
    ) {
        withLoadedSession(conversationId) { session ->
            updateChatSearchPreferences(
                session = session,
                enableWebSearch = enableWebSearch,
                builtInSearch = builtInSearch,
                updateSettings = settingsStore::update,
                persistConfig = conversationRepo::updateConversationConfig,
            )
        }
    }

    // 工作目录和配置一起按列落库；还没落过库的新会话先留在内存里，发出第一条消息时一起写入
    suspend fun updateWorkspaceCwd(conversationId: Uuid, workspaceCwd: String?) {
        withLoadedSession(conversationId) { session ->
            session.updateMetadata(
                transform = { it.copy(workspaceCwd = workspaceCwd) },
                persist = conversationRepo::updateConversationConfig,
            )
        }
    }

    suspend fun updateConversationSystemPrompt(conversationId: Uuid, systemPrompt: String?) {
        updateColumn(
            conversationId = conversationId,
            transform = { it.copy(customSystemPrompt = systemPrompt) },
            persist = { conversationRepo.updateCustomSystemPrompt(conversationId, systemPrompt) },
        )
    }

    suspend fun updateTitle(conversationId: Uuid, title: String) {
        updateColumn(
            conversationId = conversationId,
            transform = { it.copy(title = title) },
            persist = { conversationRepo.updateTitle(conversationId, title) },
        )
    }

    /**
     * 用户在聊天页改的单列字段：已落库的会话只写这一列，生成中也不会顺带写入还没生成完的回复；
     * 还没落过库的新会话整份落库，留下记录（没有内容的新会话仍然不写）。
     */
    private suspend fun updateColumn(
        conversationId: Uuid,
        transform: (Conversation) -> Conversation,
        persist: suspend () -> Unit,
    ) {
        withLoadedSession(conversationId) { session ->
            session.updateMetadata(transform, persist = { persist() })
            if (!session.existsInDatabase) session.flush()
        }
    }

    // ---- 会话元数据 ----

    private suspend fun updateConversationMetadata(
        conversationId: Uuid,
        transform: (Conversation) -> Conversation,
        persist: suspend (Conversation) -> Unit,
    ) {
        withLoadedSession(conversationId, createIfMissing = false) { session ->
            session.updateMetadata(transform, persist)
        }
    }

    suspend fun toggleConversationPinned(conversationId: Uuid) {
        updateConversationMetadata(
            conversationId = conversationId,
            transform = { it.copy(isPinned = !it.isPinned) },
            persist = { conversationRepo.updatePinStatus(conversationId, it.isPinned) },
        )
    }

    suspend fun moveConversationToAssistant(conversationId: Uuid, assistantId: Uuid) {
        updateConversationMetadata(
            conversationId = conversationId,
            // 文件夹属于助手，移动后清除原助手的文件夹归属。
            transform = { it.copy(assistantId = assistantId, folderId = null) },
            persist = { conversationRepo.updateConversationAssistant(conversationId, it.assistantId) },
        )
    }

    /**
     * 移动会话到文件夹（folderId 为 null 表示移出到未归类）。
     * 有 session 的会话先改内存，免得之后整份落库时写回旧的文件夹；没有的只改这一列，不必加载整个会话。
     */
    suspend fun moveConversationToFolder(conversationId: Uuid, folderId: Uuid?) {
        if (sessionManager.get(conversationId) == null) {
            conversationRepo.updateConversationFolderId(conversationId, folderId)
            // 写库期间页面可能刚好打开了这个会话，加载时读到的可能是旧值，再同步一次内存
            if (sessionManager.get(conversationId) == null) return
        }
        updateConversationMetadata(
            conversationId = conversationId,
            transform = { it.copy(folderId = folderId) },
            persist = { conversationRepo.updateConversationFolderId(conversationId, folderId) },
        )
    }

    /**
     * 还没开始的新会话跟随抽屉里选中的文件夹，首次落库时归入；已经落库的会话不受影响，移动走 [moveConversationToFolder]。
     */
    suspend fun updateDraftConversationFolder(conversationId: Uuid, folderId: Uuid?) {
        val folder = folderId?.let { folderRepository.getFolderById(it) }
        withLoadedSession(conversationId) { session ->
            session.updateDraft { latest ->
                // 文件夹属于助手：已被删除或不属于会话的助手时不归入
                val target = folder?.takeIf { it.assistantId == latest.assistantId }?.id
                if (latest.folderId == target) latest else latest.copy(folderId = target)
            }
        }
    }

    /**
     * 文件夹内是否存在正在生成回复的会话。
     * 仅活跃 session 可能在生成；内存态 folderId 为权威（移动会先同步内存态）。
     */
    fun hasGeneratingConversationInFolder(folderId: Uuid): Boolean {
        return sessionManager.snapshot().any { it.isGenerating && it.state.value.folderId == folderId }
    }

    /**
     * 删除文件夹（folder_id 归属会被清空，会话本身保留）。
     * 已加载的会话先改内存再删库，之后落库不会写回已删除的文件夹。
     */
    suspend fun deleteFolder(folderId: Uuid) {
        sessionManager.snapshot()
            .filter { it.isInitialized && it.state.value.folderId == folderId }
            .forEach { session ->
                // 这一列由下面删文件夹时统一清空，这里只改内存，不让会话因此变成有未落库的修改
                session.updateMetadata(
                    transform = { if (it.folderId == folderId) it.copy(folderId = null) else it },
                    persist = {},
                )
            }
        folderRepository.deleteFolder(folderId)
    }

    // ---- 删除会话 ----

    /**
     * 删除会话：停掉生成后在会话的写锁内删库，内存换成一个还没落过库的新会话。
     * 还停在这个会话上的页面看到的是空会话，之后再发消息会新建记录，不会写回已删除的那条。
     */
    suspend fun deleteConversation(conversationId: Uuid) {
        val session = sessionManager.getOrCreate(conversationId)
        discardQueuedMessages(session)
        session.replace(newConversation(conversationId), existsInDatabase = false) { previous ->
            conversationRepo.getConversationById(conversationId)?.let { conversationRepo.deleteConversation(it) }
            // 数据库那份不知道只在内存里出现过的附件
            previous?.let { filesManager.deleteChatFiles(it.files) }
        }
        sessionManager.removeIfIdle(session)
        // 会话库只属于这条会话；会话删了就不再保留，避免日后复用同一 id 时旧记忆复活。
        memoryRepository.purgeScope(MemoryScopes.sessionScope(conversationId))
        // 后台命令随会话一起终止, 撤销删除也不会恢复; 终止要等宽限期, 不阻塞删除
        appScope.launch { backgroundShellManager.killConversation(conversationId) }
    }

    suspend fun deleteConversationsOfAssistant(assistantId: Uuid) {
        val persisted = conversationRepo.getConversationsOfAssistant(assistantId).first().map { it.id }
        val loaded = sessionManager.snapshot()
            .filter { it.isInitialized && it.state.value.assistantId == assistantId }
            .map { it.id }
        (persisted + loaded).distinct().forEach { deleteConversation(it) }
    }

    private fun discardQueuedMessages(session: ConversationSession) {
        session.inbox.pause()
        session.inbox.state.value.messages.forEach { queued ->
            (session.inbox.remove(queued.id) as? QueuedMessage)?.let(::cleanupQueuedAttachments)
        }
        session.inbox.takeNotices()
    }

    // ---- 翻译消息 ----

    fun translateMessage(
        conversationId: Uuid,
        message: UIMessage,
        targetLanguage: Locale
    ) {
        appScope.launch(Dispatchers.IO) {
            sessionManager.withSession<Unit>(conversationId) { session ->
                try {
                    ensureInitialized(session)
                    val settings = settingsStore.awaitLoaded()

                    val messageText = message.parts.filterIsInstance<UIMessagePart.Text>()
                        .joinToString("\n\n") { it.text }
                        .trim()

                    if (messageText.isBlank()) return@withSession

                    val loadingText = context.getString(R.string.translating)
                    ensureInitialized(session)
                    ensureFullHistory(session)
                    session.update { it.withTranslation(message.id, loadingText) }

                    translationHandler.translateText(
                        settings = settings,
                        sourceText = messageText,
                        targetLanguage = targetLanguage
                    ) { translatedText ->
                        session.update { it.withTranslation(message.id, translatedText) }
                    }.collect()

                    session.flush()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    if (session.isInitialized) session.update { it.withTranslation(message.id, null) }
                    addError(e, conversationId, title = context.getString(R.string.error_title_translate_message))
                }
            }
        }
    }

    suspend fun clearTranslationField(conversationId: Uuid, messageId: Uuid) {
        mutate(conversationId) { it.withTranslation(messageId, null) }
    }

    // ---- 消息操作 ----

    suspend fun editMessage(
        conversationId: Uuid,
        messageId: Uuid,
        parts: List<UIMessagePart>
    ) {
        if (parts.isEmptyInputMessage()) return
        val settings = settingsStore.awaitLoaded()

        mutate(conversationId) { conversation ->
            conversation.editMessage(messageId, parts.replaceUserRegexes(settings.getStoredAssistantOf(conversation)))
        }
    }

    suspend fun forkConversationAtMessage(
        conversationId: Uuid,
        messageId: Uuid
    ): Conversation {
        val source = withLoadedSession(conversationId) { session ->
            ensureFullHistory(session)
            session.state.value
        }
        val existingTitles = conversationRepo.getTitlesOfAssistant(source.assistantId)
        val fork = source.fork(messageId, existingTitles, copyFile = ::copyChatFile)
            ?: throw NotFoundException("Message not found")
        // 新会话直接落库，打开时再从数据库加载
        val forkConversation = conversationStore.prepareWrite()(fork)
        conversationRepo.insertConversation(forkConversation)
        // 会话库跟着分支走：新分支继承分叉点之前的会话记忆，之后两边各写各的、互不覆盖。
        memoryRepository.copyScope(
            MemoryScopes.sessionScope(source.id),
            MemoryScopes.sessionScope(forkConversation.id),
        )
        memoryConsolidationScheduler.onConversationForked(forkConversation)
        return forkConversation
    }

    private fun copyChatFile(url: String): String =
        filesManager.createChatFilesByContents(listOf(url.toUri())).firstOrNull()?.toString() ?: url

    suspend fun selectMessageNode(
        conversationId: Uuid,
        nodeId: Uuid,
        selectIndex: Int
    ) {
        mutate(conversationId) { conversation ->
            val targetNode = conversation.messageNodes.firstOrNull { it.id == nodeId }
                ?: throw NotFoundException("Message node not found")
            if (selectIndex !in targetNode.messages.indices) {
                throw BadRequestException("Invalid selectIndex")
            }
            if (targetNode.selectIndex == selectIndex) return@mutate conversation
            conversation.selectBranch(nodeId, selectIndex)
        }
    }

    // 收藏记录在单独的表里，节点上的标记只用于显示，不需要落库
    suspend fun setNodeFavorite(conversationId: Uuid, nodeId: Uuid, favorite: Boolean) {
        val session = sessionManager.get(conversationId)?.takeIf { it.isInitialized } ?: return
        session.updateMetadata(transform = { it.withNodeFavorite(nodeId, favorite) }, persist = {})
    }

    suspend fun deleteMessage(
        conversationId: Uuid,
        messageId: Uuid,
        failIfMissing: Boolean = true,
    ) {
        withLoadedSession<Unit>(conversationId) { session ->
            ensureFullHistory(session)
            session.withStoppedJobs(pauseInbox = true) {
                session.update { conversation ->
                    conversation.deleteMessage(messageId)
                        ?: if (failIfMissing) throw NotFoundException("Message not found") else conversation
                }
                session.flush()
            }
            dispatchInbox(conversationId)
        }
    }

    suspend fun deleteMessage(
        conversationId: Uuid,
        message: UIMessage,
    ) {
        deleteMessage(conversationId, message.id, failIfMissing = false)
    }

    // 不清理会话缓存
    suspend fun stopGeneration(conversationId: Uuid) {
        val session = sessionManager.get(conversationId) ?: return
        val jobs = synchronized(session) {
            session.inbox.pause()
            session.cancelJobs()
        }
        if (jobs.isEmpty()) return
        jobs.forEach { it.join() }
        if (session.isInitialized) finishInterruptedPendingTools(session)
    }
}

// 一批工具按顺序执行，最后一个有了 output 就说明这一步的工具都执行完了。
// 模型开始输出新内容后末尾不再是工具，流式生成中的内容也满足不了这个条件，
// 所以只在这完整的一步上落库，不会把半截流式消息写进库
internal fun UIMessage.endsWithExecutedTool(): Boolean {
    val last = parts.lastOrNull()
    return last is UIMessagePart.Tool && last.isExecuted && getTools().all { it.isExecuted }
}

/**
 * 只有完整历史才能落库或做差异：窗口态少了节点，而 `Conversation.files` 由节点推导，
 * 拿窗口当差异基准会把数据库里仍存在的节点与附件当成「已删除」。
 * 放在文件级 internal 函数里，回归用例不必构造整个 ChatService。
 */
internal fun requireFullHistorySnapshot(current: Conversation, previous: Conversation?) {
    check(current.historyComplete) {
        "Refusing to write windowed conversation ${current.id}: full history was not loaded"
    }
    check(previous == null || previous.historyComplete) {
        "Refusing to diff conversation ${current.id} against a windowed baseline"
    }
}
