package me.rerere.rikkahub.service

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rerere.ai.ui.finishReasoning
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.isAwaitingToolApproval
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlin.uuid.Uuid

private const val TAG = "ConversationSession"
private const val IDLE_TIMEOUT_MS = 5_000L

/** 会话的持久化，由 ChatService 实现 */
interface ConversationStore {
    /**
     * 落库前对会话的补全（比如把助手配置固定到会话上），结果同样写回内存。
     * 返回的变换在最新状态上原子执行，不能挂起。
     */
    suspend fun prepareWrite(): (Conversation) -> Conversation

    /** [previous] 是上次落库或加载时的状态，从未落库的新会话为 null */
    suspend fun write(previous: Conversation?, current: Conversation)
}

/**
 * 一个会话在内存中的状态，加载之后它就是唯一的权威：所有修改都在最新状态上做变换，
 * 落库时写入内存此刻的内容，不接受外部传入的整份快照，数据库里的旧版本也不会再读回来覆盖内存。
 */
class ConversationSession(
    val id: Uuid,
    initial: Conversation,
    private val scope: CoroutineScope,
    private val store: ConversationStore,
    private val onIdle: (Uuid) -> Unit,
    private val onGenerationFinished: (Uuid, Throwable?) -> Unit = { _, _ -> },
) {
    // 会话状态
    private val _state = MutableStateFlow(initial)
    val state: StateFlow<Conversation> = _state.asStateFlow()
    private val initializationMutex = Mutex()
    private val writeMutex = Mutex()
    private val taskMutationMutex = Mutex()

    @Volatile
    private var stoppingJobs = false

    @Volatile
    internal var titleRevision = 0L
        private set

    @Volatile
    var isInitialized = false
        private set

    // 上次落库、加载或新建时的状态，内存还是这个实例就说明没有要落库的修改；只在 writeMutex 内修改。
    //
    // 它也可能是**窗口态**：裁剪成最近一页之后，数据库才是全量历史的权威，这里只留一份同样大小的
    // 窗口做「有没有改动」的比较，不再抓着已经裁掉的那 9,880 个节点。窗口基线永远不会被当成完整
    // 快照拿去落库或做差异计算——`flush()` 会拒绝，`ChatService.write` 也会再查一次。
    private var lastWritten: Conversation = initial

    @Volatile
    var existsInDatabase = false
        private set

    // 每次 [replace] 加一：跨挂起点的操作据此发现会话已经被删除或整条换掉，不再把结果写进去
    @Volatile
    var incarnation = 0
        private set

    val inbox = ConversationInbox()
    private val attachmentCache = SessionAttachmentReferenceCache()
    private val _attachmentRevision = MutableStateFlow(0L)
    internal val attachmentRevision: StateFlow<Long> = _attachmentRevision.asStateFlow()
    private var historySubmitted = false

    // 裁剪成窗口后，窗口外那些节点（数据库里仍在）的附件 URL。只存字符串：保护集合要有它们，
    // 但不能因此把 9,880 个节点留在内存里。全量回到内存时清空。
    private var offWindowHistoryUrls: Set<String> = emptySet()
    private var offWindowHistoryUrlsComplete: Boolean = true

    /** Read current sources together, never a stale combined inbox/history pair during dispatch. */
    @Synchronized
    internal fun attachmentReferenceSnapshot(): SessionAttachmentReferences = attachmentCache.snapshot(
        conversation = state.value,
        historyComplete = isInitialized && state.value.historyComplete,
        historySubmitted = historySubmitted,
        inbox = inbox.state.value,
        submitting = submittingMessage,
        persistedHistoryUrls = offWindowHistoryUrls,
        persistedHistoryUrlsComplete = offWindowHistoryUrlsComplete,
    )

    @Synchronized
    internal fun updateSubmittedHistory(transform: (Conversation) -> Conversation): Conversation {
        val updated = update(transform)
        historySubmitted = true
        _attachmentRevision.value++
        return updated
    }

    /**
     * 页面切换和 SSE 重连只加载一次。[load] 返回 null 表示数据库里没有这个会话，改用 [create] 新建。
     * 加载完成前会话不接受修改，所以不会出现加载结果覆盖新内容的情况。
     */
    suspend fun initialize(
        load: suspend () -> Conversation?,
        create: suspend () -> Conversation = { throw IllegalStateException("Conversation $id not found") },
    ) {
        initializationMutex.withLock {
            if (isInitialized) return
            val loaded = load()
            val conversation = loaded ?: create()
            require(conversation.id == id)
            writeMutex.withLock {
                lastWritten = conversation
                existsInDatabase = loaded != null
            }
            synchronized(this) {
                _state.value = conversation
                isInitialized = true
                offWindowHistoryUrls = emptySet()
                offWindowHistoryUrlsComplete = true
                // 窗口加载时只拿到了最近一页，不能把它当成“历史已完整”去参与附件保护判断。
                historySubmitted = loaded != null && loaded.historyComplete
                _attachmentRevision.value++
            }
        }
    }

    /**
     * 把数据库里的完整历史换进内存。窗口加载只用于阅读；编辑、删除、重新生成、导出等会落库或
     * 依赖全量索引的操作必须先经过这里，否则 `updateConversation` 的 delete+insert 会丢掉未加载的节点。
     */
    suspend fun ensureFullHistory(load: suspend () -> Conversation?) {
        if (!isInitialized) {
            initialize(load)
            return
        }
        initializationMutex.withLock {
            // 读库前的这一帧：读完之后要拿它判断窗口态在这期间有没有被改过
            val window = state.value
            if (window.historyComplete) return
            val full = load() ?: throw IllegalStateException("Conversation $id disappeared while loading history")
            require(full.id == id)
            writeMutex.withLock {
                synchronized(this) {
                    // 读库期间会话可能已经被改过（换模型、切搜索、改标题、收藏……都只改内存和单列，
                    // 不会先补全历史）。整份换成数据库快照会把内存改回旧值，而且会被当成「没有未落库的
                    // 修改」，之后既不会自己写回，还会在下次落库时把旧值写进数据库。
                    val newest = _state.value
                    _state.value = if (newest === window) full else full.withNewerWindow(newest)
                    historySubmitted = true
                    // 全量已回到内存，节点本身就是保护来源，不必再留一份 URL 副本
                    offWindowHistoryUrls = emptySet()
                    offWindowHistoryUrlsComplete = true
                    _attachmentRevision.value++
                }
                // 基线始终是数据库里那份：合并进来的内存修改还没落库，下一次 flush 要把它写回去。
                // 没有并发修改时 _state.value 就是 full，基线与状态一致，flush 照旧跳过。
                lastWritten = full
            }
        }
    }

    /**
     * 把整段历史 [full] 和读库期间更新过的窗口 [newest] 合并：同 id 的节点以内存里的为准，
     * 窗口里新增的节点接在末尾，其余会话字段（标题、配置、文件夹、收藏标记等）同样以内存为准。
     * 数据库里被窗口遮住的那部分节点只可能来自 [full]，不会因为合并不见。
     */
    private fun Conversation.withNewerWindow(newest: Conversation): Conversation {
        val newerNodes = newest.messageNodes.associateBy { it.id }
        val nodes = messageNodes.map { node -> newerNodes[node.id] ?: node }
        val known = nodes.mapTo(HashSet()) { it.id }
        val appended = newest.messageNodes.filterNot { it.id in known }
        val merged = if (appended.isEmpty()) nodes else nodes + appended
        return newest.copy(
            messageNodes = merged,
            // 历史窗口的边界仍以数据库读到的那份为准，只有节点内容取自内存
            historyStart = historyStart,
            historyTotal = maxOf(historyTotal, merged.size),
            historyComplete = historyComplete,
        )
    }

    /**
     * 生成结束且没有页面引用时，把内存里的完整历史裁回最近一页。
     * 数据库仍保留全量；后续任何编辑/生成会重新 [ensureFullHistory]，所以不能在这里丢数据。
     * 有页面引用时不裁剪：用户可能正停在历史中，强行换数组会导致滚动跳动。
     */
    @Synchronized
    fun trimHistoryToRecent(keep: Int = 120): Boolean {
        if (!isInitialized || !_state.value.historyComplete || isGenerating || refCount.get() > 0) return false
        if (inbox.state.value.items.isNotEmpty()) return false
        val current = _state.value
        // 只裁已经落库且内存与 lastWritten 一致的状态；有未落库修改时先让 flush 完成。
        if (!existsInDatabase || lastWritten !== current) return false
        val total = current.messageNodes.size
        if (total <= keep) return false
        val trimmed = current.copy(
            messageNodes = current.messageNodes.takeLast(keep),
            historyStart = total - keep,
            historyTotal = total,
            historyComplete = false,
        )
        // 先把窗口外节点的附件 URL 收下来（只留字符串），再释放节点
        val offWindow = collectRuntimeAttachmentReferences(
            current.messageNodes.asSequence()
                .flatMap { it.messages.asSequence() }
                .flatMap { it.parts.asSequence() },
        )
        offWindowHistoryUrls = offWindow.urls
        offWindowHistoryUrlsComplete = offWindow.complete
        // 附件引用的缓存用节点对象做键，是会话之外唯一还抓着这批节点的地方：不跟状态一起换掉，
        // 被裁下去的 9,880 个节点（连同消息、附件 URI）会一直挂在缓存里，等于这次裁剪没释放内存。
        attachmentCache.forgetAll()
        _state.value = trimmed
        // 基线跟着换成同一份窗口：否则被裁掉的 9,880 个节点会一直挂在会话上，等于没释放内存。
        // 它是窗口基线，flush 不会拿它落库；重新载入全量后由 ensureFullHistory / replaceHistoryWindow 恢复。
        lastWritten = trimmed
        _attachmentRevision.value++
        return true
    }

    /** 仅用于把数据库里更早的一页拼到窗口前面；不改变“数据库里有什么”。 */
    fun replaceHistoryWindow(transform: (Conversation) -> Conversation): Conversation =
        synchronized(this) {
            check(isInitialized) { "Conversation $id is not loaded yet" }
            val updated = transform(_state.value)
            require(updated.id == id)
            _state.value = updated
            // 拼到最早一页时窗口又变成全量：此时内存和数据库一致，写入基线必须跟着变成全量，
            // 否则下一次 flush 会拿窗口当差异基准，把没加载到的节点连同附件一起当成「已删除」。
            if (updated.historyComplete) {
                lastWritten = updated
                offWindowHistoryUrls = emptySet()
                offWindowHistoryUrlsComplete = true
            }
            _attachmentRevision.value++
            updated
        }

    /**
     * 所有权探针：会话自己（不含外部调用方）还持有多少个节点。
     * 裁剪后应当只有一页；测试用它证明完整列表已经释放，不依赖强制 GC 或固定延时。
     */
    internal val retainedNodeCount: Int
        get() = synchronized(this) { maxOf(_state.value.messageNodes.size, lastWritten.messageNodes.size) }

    /**
     * 会话自己在状态之外还抓着多少个节点（附件引用缓存的键）。
     *
     * 和 [retainedNodeCount] 一起看才完整：状态已经裁到一页、缓存里却还留着整份历史，
     * 节点就仍然活着。裁剪必须让两个数字同时落到窗口大小。
     */
    internal val retainedAttachmentCacheCount: Int
        get() = synchronized(this) { attachmentCache.retainedNodeCount }

    /** 在最新状态上修改会话，只改内存；需要落库时之后调用 [flush] */
    fun update(transform: (Conversation) -> Conversation): Conversation = checkNotNull(tryUpdate(transform))

    /** 同 [update]，[transform] 返回 null 表示没什么可改的，这时不修改并返回 null */
    @Synchronized
    fun tryUpdate(transform: (Conversation) -> Conversation?): Conversation? {
        check(isInitialized) { "Conversation $id is not loaded yet" }
        val updated = transform(_state.value) ?: return null
        require(updated.id == id)
        if (updated.title != _state.value.title) titleRevision++
        _state.value = updated
        return updated
    }

    /**
     * 把内存此刻的状态落库。落库串行执行，每次都读取最新状态，后执行的一定带着更新的内容；
     * 和上次落库相比没有修改，或者是还没内容的新会话时不写。
     */
    suspend fun flush(): Conversation {
        if (!isInitialized) return state.value
        return writeMutex.withLock {
            val latest = state.value
            check(latest.historyComplete) {
                "Refusing to persist a windowed conversation ${latest.id}: load full history before mutation"
            }
            if (latest === lastWritten) return@withLock latest
            // 还没内容的新会话不落库，也不能提前固定配置：会话开始前聊天页的修改要写回助手
            if (!existsInDatabase && latest.title.isBlank() && latest.messageNodes.isEmpty()) {
                return@withLock latest
            }
            val current = update(store.prepareWrite())
            store.write(previous = lastWritten.takeIf { existsInDatabase }, current = current)
            lastWritten = current
            synchronized(this) {
                existsInDatabase = true
                historySubmitted = true
                _attachmentRevision.value++
            }
            current
        }
    }

    /**
     * 只修改还没落库的新会话，只改内存，首次落库时一并写入；会话已经落库时不修改，返回 false。
     * 在 [flush] 的锁内判断，不会和首次落库交错
     */
    internal suspend fun updateDraft(transform: (Conversation) -> Conversation): Boolean {
        return writeMutex.withLock {
            if (existsInDatabase) return@withLock false
            update(transform)
            true
        }
    }

    /**
     * 只更新部分列的元数据：改内存，再按列落库，不重写消息节点。
     * 修改和落库都在 [flush] 的锁内进行，落库的先后与内存修改的先后一致。
     *
     * @param expectedIncarnation 跨挂起点的操作在开始时记下的 [incarnation]。[replace] 在同一把锁内递增它，
     * 所以在锁内比较才可靠：会话在这期间被删除或整条换掉时不写入，返回 false
     */
    internal suspend fun updateMetadata(
        transform: (Conversation) -> Conversation,
        persist: suspend (Conversation) -> Unit,
        expectedIncarnation: Int = incarnation,
        expectedTitleRevision: Long? = null,
    ): Boolean {
        return writeMutex.withLock {
            val (before, updated) = synchronized(this) {
                if (incarnation != expectedIncarnation ||
                    (expectedTitleRevision != null && titleRevision != expectedTitleRevision)
                ) return@withLock false
                val before = _state.value
                before to update(transform)
            }
            persist(updated)
            // 改之前内存和数据库一致，按列写完两边又一致了，回收时不必整份重写；
            // 之后如果又有别的修改，内存已经不是 updated 这个实例，仍然算作没落库
            if (existsInDatabase && lastWritten === before) lastWritten = updated
            true
        }
    }

    /**
     * 整条替换会话（删除、撤销删除）：先停止并等待所有任务，在锁内改写数据库，再把内存换成与之一致的状态。
     * 页面和 SSE 仍然持有同一个会话对象，直接看到新状态，引用计数也不受影响。
     *
     * @param write 改写数据库；参数是替换前的内存状态，会话还没加载时为 null
     */
    internal suspend fun replace(
        conversation: Conversation,
        existsInDatabase: Boolean,
        write: suspend (previous: Conversation?) -> Unit,
    ) {
        require(conversation.id == id)
        withStoppedJobs {
            // 正在进行的加载结束后才替换，否则加载结果会盖掉替换后的状态
            initializationMutex.withLock {
                writeMutex.withLock {
                    write(state.value.takeIf { isInitialized })
                    synchronized(this) {
                        _state.value = conversation
                        isInitialized = true
                        offWindowHistoryUrls = emptySet()
                        offWindowHistoryUrlsComplete = true
                        historySubmitted = existsInDatabase
                        _attachmentRevision.value++
                        incarnation++
                        titleRevision++
                    }
                    lastWritten = conversation
                    this.existsInDatabase = existsInDatabase
                }
            }
            processingStatus.value = null
            replyMessageId.value = null
            generationStartedAt.value = null
        }
    }

    /** 关闭任务注册后才快照取消；收尾和修改完成前，队列回调也不得注册新任务。 */
    internal suspend fun <T> withStoppedJobs(
        pauseInbox: Boolean = false,
        block: suspend () -> T,
    ): T = taskMutationMutex.withLock {
        val jobs = synchronized(this) {
            stoppingJobs = true
            if (pauseInbox && activeJobs.isNotEmpty()) inbox.pause()
            cancelJobs()
        }
        try {
            // 即使调用方取消，也先等待旧任务结束，不能带着仍会写入的旧任务重新打开门禁。
            withContext(NonCancellable) { jobs.forEach { it.join() } }
            block()
        } finally {
            synchronized(this) { stoppingJobs = false }
        }
    }

    // 失败和取消也必须保存已收到的内容，且保存完成前不能释放生成任务。
    suspend fun finishGeneration(): Conversation = withContext(NonCancellable) {
        update { current ->
            current.copy(
                messageNodes = current.messageNodes.map { node ->
                    node.copy(messages = node.messages.map { it.finishReasoning() })
                },
                updateAt = Instant.now(),
            )
        }
        flush()
    }

    // 从队列取出到写入会话历史之间，附件仍需作为有效引用保留。
    private var _submittingMessage: QueuedMessage? = null
    var submittingMessage: QueuedMessage?
        get() = synchronized(this) { _submittingMessage }
        internal set(value) {
            synchronized(this) {
                _submittingMessage = value
                _attachmentRevision.value++
            }
        }

    // 原子引用计数
    private val refCount = AtomicInteger(0)

    // 处理状态（如 OCR 识别中）
    val processingStatus = MutableStateFlow<String?>(null)

    // 最近一轮正在写的助手消息，这一轮还没有输出时为空。重新生成较早的消息时它不在会话末尾，
    // 生成期间那个节点还可能被切到别的分支，只能按 id 找
    val replyMessageId = MutableStateFlow<Uuid?>(null)

    // 最近一次生成任务开始的时间，用来认出这一轮报的错。在任务启动前同步记下，任务里报的错不会早于它
    val generationStartedAt = MutableStateFlow<Long?>(null)

    // 生成任务（内聚在 session 中）
    private val _generationJob = MutableStateFlow<Job?>(null)
    private val activeJobs = mutableSetOf<Job>()
    val generationJob: StateFlow<Job?> = _generationJob.asStateFlow()
    val isGenerating: Boolean get() = _generationJob.value?.isActive == true

    // 任务槽里的任务在做什么；槽空着时是 null。界面靠它区分生成回复和压缩上下文
    private val _activity = MutableStateFlow<SessionActivity?>(null)
    val activity: StateFlow<SessionActivity?> = _activity.asStateFlow()

    /**
     * 能否自动开始下一轮（收件箱派发、自动压缩）：任务槽空着，且这一轮没有在等工具审批。
     * 压缩也占任务槽，所以压缩期间同样不会开始。
     */
    val canStartNextTurn: Boolean
        get() = !stoppingJobs && _generationJob.value == null && !state.value.isAwaitingToolApproval

    // 自动压缩已经为哪条回复试过；压缩失败后不再为同一条回复反复重试
    @Volatile
    var autoCompressedReplyId: Uuid? = null

    val isInUse: Boolean
        get() = refCount.get() > 0 || _generationJob.value != null ||
            inbox.state.value.items.isNotEmpty()

    // 空闲检查任务
    private var idleCheckJob: Job? = null

    internal fun acquire(): Int = refCount.incrementAndGet().also {
        cancelIdleCheck()
    }

    internal fun release(): Int = refCount.decrementAndGet().also {
        if (it <= 0) {
            // 标题/建议等后台任务释放最后一个引用后，补一次生成结束时的裁剪。
            trimHistoryToRecent()
            scheduleIdleCheck()
        }
    }

    /** 不替换、更不取消已有任务。只在持有任务槽的锁时创建和注册惰性任务。 */
    @Synchronized
    internal fun tryStartJobWhenIdle(create: () -> Job): Boolean {
        if (stoppingJobs || activeJobs.isNotEmpty() || _generationJob.value != null) return false
        setJob(create(), cancelPrevious = false)
        return true
    }

    @Synchronized
    fun setJob(job: Job?, cancelPrevious: Boolean = true, activity: SessionActivity = SessionActivity.Generating) {
        if (job != null && stoppingJobs) {
            job.cancel(CancellationException("Conversation $id is closing"))
            return
        }
        val previous = _generationJob.value
        if (job != null) generationStartedAt.value = System.currentTimeMillis()
        // 先于任务槽更新，界面看到新任务时类型已经对了
        _activity.value = activity.takeIf { job != null }
        _generationJob.value = job
        if (cancelPrevious) previous?.cancel()
        if (job != null) activeJobs.add(job)
        job?.invokeOnCompletion { cause ->
            synchronized(this) {
                activeJobs.remove(job)
                // Also propagate cancellation when a queued coroutine never entered its body.
                if (!cancelPrevious && cause is CancellationException) previous?.cancel()
                // A replaced job must not clear or advance its successor.
                if (_generationJob.compareAndSet(job, null)) {
                    _activity.value = null
                    onGenerationFinished(id, cause)
                    if (refCount.get() <= 0) scheduleIdleCheck()
                }
            }
        }
        job?.start()
    }

    fun getJob(): Job? = _generationJob.value

    /** 占着任务槽的任务中途换了在做的事（生成回复的中途压缩上下文）；槽空着时不改 */
    @Synchronized
    fun setActivity(activity: SessionActivity) {
        if (_generationJob.value != null) _activity.value = activity
    }

    @Synchronized
    fun cancelJobs(): List<Job> = activeJobs.toList().also { jobs ->
        // Cancel waiters first so a predecessor finishing cannot start the next approval.
        jobs.asReversed().forEach { it.cancel() }
    }

    private fun scheduleIdleCheck() {
        idleCheckJob?.cancel()
        idleCheckJob = scope.launch {
            delay(IDLE_TIMEOUT_MS)
            if (refCount.get() <= 0 && !isGenerating) {
                // 回收前把只改了内存的内容落库；落库失败就留在内存里，等下次释放引用或生成结束时再检查。
                // 还没落过库的会话不在这里新建：只打开过、没发过消息的新会话不该留下记录
                try {
                    // 已裁剪成窗口态时数据库本来就是全量，不需要也不能整份回写。
                    if (existsInDatabase && state.value.historyComplete) flush()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to persist conversation $id before eviction", e)
                    return@launch
                }
                onIdle(id)
            }
        }
    }

    private fun cancelIdleCheck() {
        idleCheckJob?.cancel()
        idleCheckJob = null
    }

    /**
     * 只是被 Flow 访问器（[ConversationSessionManager.getConversationFlow] 等）顺手创建的占位会话：
     * 没有任何一方调用过 [acquire]，也不会有任务结束来触发回收，不排一次检查它就会永远留在注册表里。
     *
     * 为什么会永远留着：注册表的唯一出口是 [ConversationSessionManager.removeIfIdle]，而它只由
     * [release] 之后的空闲检查或任务结束调用。Web API 按 id 读一次会话、浮动窗读一次状态，
     * 就会新建一条占位会话，并且再也不释放 —— 一个 id 一条，注册表只增不减，而
     * `observeRuntimeAttachmentReferences` 会对注册表里的**所有**会话做 combine，越攒越慢。
     *
     * 只回收**从未被加载**的占位会话：一旦有数据进来，外部可能正拿着它的 Flow，
     * 回收之后那个 Flow 会永远停在旧对象上。有数据之后的生命周期仍由 [acquire]/[release] 决定，
     * 与本次改动之前完全一致。
     */
    internal fun schedulePlaceholderIdleCheck() {
        synchronized(this) {
            if (isInitialized || refCount.get() > 0 || _generationJob.value != null) return
        }
        idleCheckJob?.cancel()
        idleCheckJob = scope.launch {
            delay(IDLE_TIMEOUT_MS)
            val evict = synchronized(this@ConversationSession) {
                !isInitialized && refCount.get() <= 0 && !isGenerating &&
                    inbox.state.value.items.isEmpty()
            }
            // 占位会话里没有内容，不需要像 [scheduleIdleCheck] 那样先落库
            if (evict) onIdle(id)
        }
    }

    @Synchronized
    fun cleanup() {
        _generationJob.value = null
        cancelJobs()
        idleCheckJob?.cancel()
        idleCheckJob = null
        // 会话被注册表回收，但页面/事件流可能还短暂持有这个对象：附件引用的节点键一起放掉，
        // 否则整份历史会跟着这个已经「死掉」的会话继续常驻。
        attachmentCache.forgetAll()
    }
}

/** Serialize approval saves without cancelling earlier decisions; stopping cancels the whole chain. */
/** 会话任务槽里的任务类型 */
enum class SessionActivity {
    /** 生成回复：发送、重新生成、审批后继续 */
    Generating,

    /** 压缩上下文：手动或自动 */
    Compressing,
}

internal suspend fun afterPreviousGeneration(previous: Job?, block: suspend () -> Unit) {
    try {
        previous?.join()
        block()
    } catch (e: CancellationException) {
        previous?.cancel()
        withContext(NonCancellable) { previous?.join() }
        throw e
    }
}
