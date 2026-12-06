package me.rerere.rikkahub.data.ai.memory

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.estimateTokenCount
import me.rerere.rikkahub.data.ai.prompts.buildRecallDataPrompt
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.MemoryFile
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

/**
 * 聊天注入只用到记忆库的两件事：按当前问题检索、读固定文件（偏好）。
 *
 * 抽成接口不是为了多一层抽象，而是让「这一轮到底往请求里塞了什么文本」能在纯 JVM 用例里断言，
 * 不用起 Room、不用真模型。
 */
internal interface MemoryRecallStore {
    suspend fun search(scope: String, query: String): RecallResult

    suspend fun file(scope: String, path: String): MemoryFile?

    /** 核心关系层只读少量目录（如进行中的事项）；默认实现让纯检索用例不必关心它。 */
    suspend fun list(scope: String, prefix: String, limit: Int): List<MemoryFile> = emptyList()
}

/** 一轮聊天最终会注入请求的记忆上下文；[prompt] 是追加到最新用户消息末尾的那段文本。 */
internal class RecallInjection(
    /** 这次读的是哪个记忆库：助手独立的，还是 useGlobalMemory 打开的全局库 */
    val scope: String,
    val prompt: String,
    /** 检索命中的原始路径，用于本地诊断；提示词里的路径清单还要经过预算裁剪。 */
    val matches: List<String>,
    val excerpts: List<RecallExcerpt>,
    val elapsedMillis: Long,
    val query: String,
    val considered: Int,
    val filtered: Int,
    val broad: Boolean,
    val filterReasons: Map<String, Int>,
)

/**
 * 算出这一轮要注入的记忆上下文。返回 null 表示「什么都不加」。
 *
 * 几条约定都有对应用例盯着：
 * - [Assistant.enableMemory] 为 false 时立刻返回 null，**并且一次都不碰记忆库**：关掉记忆就该不检索、不注入；
 * - 作用域只取 [memoryId]：助手独立库与全局库互不可见，换助手不会串库；
 * - [Assistant.autoConsolidateMemory] 只决定后台要不要自动整理，和这里的召回无关；
 * - 记忆库空着时不给没有工具的模型塞空的「背景记录」；带工具的模型仍要拿到写记忆的规则。
 */
internal suspend fun buildRecallInjection(
    assistant: Assistant,
    query: String,
    hasTools: Boolean,
    store: MemoryRecallStore,
    conversationId: Uuid? = null,
    projectAvailable: Boolean = true,
    /** 连续性四层共用一个总预算时，动态层只能拿剩下的额度；null 表示沿用助手配置。 */
    tokenBudgetOverride: Int? = null,
    /** 核心关系层已经带过偏好文件时置 false，避免同一段文本在请求里出现两次。 */
    includePreferences: Boolean = true,
    /** 核心层已经注入过的文件路径；动态层不再重复召回同一份内容。 */
    excludePaths: Set<String> = emptySet(),
): RecallInjection? {
    if (!assistant.enableMemory) return null
    val entries = MemoryScopes.visibleScopes(assistant, conversationId, projectAvailable)
    // 项目模式但项目已被删除/未绑定：不读任何库，也不回退个人库。
    if (entries.isEmpty()) return null
    val primaryScope = entries.first().scope
    val clock = TimeSource.Monotonic.markNow()
    // 多作用域召回：私有库优先，再并入显式共享 / 项目 / 会话库；同路径只保留最先出现的一条。
    val recalls = entries.map { entry -> store.search(entry.scope, query) }
    val merged = mergeRecalls(recalls)
    // 预算按 Token 计，和消息用量共用同一套可解释的本地估算（ai 模块 estimateTokenCount）。
    // 字符上限沿用 #239 的候选准入规则（约两个字符一个 Token），保证超长/转义后放不下的
    // 高排名条目不占后续条目的机会；中文/日文/韩文另受 Token 上限约束——它们在估算里
    // 接近 1 字 1 Token，只靠字符口径会让注入最多超出配置预算一倍。
    val configuredBudget = assistant.memoryRecallTokenBudget.coerceIn(500, 4_000)
    val tokenBudget = tokenBudgetOverride?.coerceIn(0, configuredBudget) ?: configuredBudget
    if (tokenBudget <= 0) return null
    val maxChars = 2 * tokenBudget
    // 偏好每轮都算相关，优先用注入预算；核心层已经带过时不再重复。
    val preferences = if (includePreferences) {
        // 与核心层同一口径：移入「最近删除」的偏好不能再每轮注入。
        // 只判断 isOutdated 时，用户删掉的偏好仍会从这条直读路径回到请求里，删除等于没生效。
        store.file(primaryScope, MemoryFile.PREFERENCES_PATH)
            ?.takeUnless { it.isOutdated || it.isDeleted }
    } else {
        null
    }
    // The renderer owns the aggregate allowance. An earlier candidate may not fit
    // once its path/text is escaped; it must not consume a later candidate's opportunity.
    // 偏好文件整段注入（每轮都算相关，不该被这一轮的问题筛掉）；召回到的记忆按本轮问题挑条目，
    // 避免一个领域文件里无关的事实占掉预算，也避免答案条目排在 1 250 字符之后被整段截掉。
    // 焦点只算一次：同一轮注入里所有候选文件用同一份查询词面。
    val focus = RecallEntryFocus.of(query)
    val excerpts = (listOfNotNull(preferences) + merged.files.filter {
        it.path != preferences?.path &&
            it.path !in excludePaths &&
            (includePreferences || it.path != MemoryFile.PREFERENCES_PATH)
    })
        .mapNotNull { file ->
            val fileFocus = if (file.path == preferences?.path) null else focus
            recallExcerpts(listOf(file), maxChars, fileFocus).singleOrNull()
        }
    val matches = merged.files.map { it.path }
    // 按实际发出的 JSON（说明、转义、路径清单）逐字估算；召回现在是独立消息，正文即上限，
    // 不再为旧实现里接在用户消息前的两个换行预留字符。
    val payload = fitRecallDataPrompt(excerpts, matches, hasTools, maxChars, tokenBudget)
        ?: return null
    return RecallInjection(
        scope = primaryScope,
        prompt = payload.prompt,
        matches = matches,
        excerpts = payload.excerpts,
        elapsedMillis = clock.elapsedNow().inWholeMilliseconds,
        query = merged.query.take(200),
        considered = merged.considered,
        filtered = merged.filtered,
        broad = merged.broad,
        filterReasons = merged.filterReasons,
    )
}

/** 把多个作用域的召回结果合并成一份：文件按作用域优先级去重拼接，诊断计数累加。 */
private fun mergeRecalls(recalls: List<RecallResult>): RecallResult {
    if (recalls.size == 1) return recalls.single()
    val seen = HashSet<String>()
    val files = recalls.flatMap { it.files }.filter { seen.add(it.path) }
    val considered = recalls.sumOf { it.considered }
    val filtered = recalls.sumOf { it.filtered }
    val broad = recalls.any { it.broad }
    val filterReasons = recalls.fold(mutableMapOf<String, Int>()) { acc, result ->
        result.filterReasons.forEach { (reason, count) -> acc[reason] = (acc[reason] ?: 0) + count }
        acc
    }
    val decisions = recalls.flatMap { it.decisions }.take(RecallResult.DECISION_LIMIT)
    return RecallResult(
        files = files,
        considered = considered,
        filtered = filtered,
        query = recalls.firstOrNull()?.query.orEmpty(),
        broad = broad,
        filterReasons = filterReasons,
        decisions = decisions,
    )
}

private data class FittedRecallData(val prompt: String, val excerpts: List<RecallExcerpt>)

/**
 * 对最终可发送文本做 Token 预算，而不是给尚未转义的正文做预算。保持偏好和检索排名，
 * 截短正文时不拆 UTF-16 代理对；只有剩余空间才用于补充可供工具读取的路径。
 */
private fun fitRecallDataPrompt(
    excerpts: List<RecallExcerpt>,
    matches: List<String>,
    hasTools: Boolean,
    maxChars: Int,
    maxTokens: Int,
): FittedRecallData? {
    // 双上限：字符上限保持候选准入语义，Token 上限兜住「字符少但每字都贵」的 CJK 文本。
    fun fits(text: String): Boolean = text.length <= maxChars && estimateTokenCount(text) <= maxTokens
    var prompt = buildRecallDataPrompt(emptyList(), emptyList(), hasTools)
    if (!fits(prompt)) return null
    val fitted = mutableListOf<RecallExcerpt>()
    val includedBodies = mutableSetOf<String>()
    for (excerpt in excerpts) {
        if (excerpt.content in includedBodies) continue
        val whole = buildRecallDataPrompt(fitted + excerpt, emptyList(), hasTools)
        if (fits(whole)) {
            fitted.add(excerpt)
            includedBodies.add(excerpt.content)
            prompt = whole
            continue
        }
        var low = 1
        var high = excerpt.content.length - 1
        var best: RecallExcerpt? = null
        while (low <= high) {
            val mid = low + (high - low) / 2
            val prefix = excerpt.content.take(mid).trimEnd().trimEnd { it.isHighSurrogate() }
            val shortened = excerpt.copy(content = prefix)
            val rendered = buildRecallDataPrompt(fitted + shortened, emptyList(), hasTools)
            if (fits(rendered)) {
                if (prefix.isNotBlank()) {
                    best = shortened
                    prompt = rendered
                }
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        if (best != null) {
            fitted.add(best)
            includedBodies.add(excerpt.content)
        }
    }
    val paths = mutableListOf<String>()
    if (hasTools) {
        for (path in matches.distinct()) {
            val rendered = buildRecallDataPrompt(fitted, paths + path, hasTools)
            if (fits(rendered)) {
                paths.add(path)
                prompt = rendered
            }
        }
    }
    // 没有可发送的数据时不附加空召回。稳定的工具规则仍由 ChatRequestFactory 单独提供。
    return if (fitted.isEmpty() && paths.isEmpty()) null else FittedRecallData(prompt, fitted)
}

internal val UIMessage.isRecallUser: Boolean
    get() = role == MessageRole.USER && !isSynthetic && !isNoticeOnly && !isContextCheckpoint

/**
 * 把召回文本作为**单独一条合成用户消息**接在最新一条用户消息之后。
 *
 * 三层约束决定了这个位置：
 *
 * 1. 不能进系统消息。检索结果随问题变化，放进系统消息会把整段历史前缀改掉，所有按前缀
 *    工作的缓存都失效（这是 RM-031 修掉的老问题）。
 * 2. 也不能并进用户消息本身。用户消息随后会作为历史进入下一轮请求，一旦被追加过召回，
 *    下一轮同一位置就逐字不同：前缀从这轮问题开始作废，粘进来的大段原文（粘贴代码、
 *    长引用）也跟着一起重算。拆成独立消息后，用户消息保持原样，可复用的前缀包含它。
 * 3. 位置固定在「最新用户消息之后」，多步工具调用之间不会漂移。
 *
 * 这条合成消息只存在于本次请求，不写回会话历史：删除/更新记忆后下一轮自然消失，
 * 也不影响别的助手（[scope] 由调用方按助手记忆库决定）。
 *
 * [injection] 为 null 时原样返回同一个列表——关掉记忆的会话不该看到任何多出来的东西。
 */
internal fun List<UIMessage>.withRecallInjection(
    injection: RecallInjection?,
    latestUserId: Uuid? = null,
): List<UIMessage> {
    if (injection == null) return this
    val index = indexOfLast { it.isRecallUser && (latestUserId == null || it.id == latestUserId) }
    // Never turn omitted history into a system message: some providers pick only the first one.
    if (index < 0) return this
    val target = this[index]
    val recallMessage = UIMessage(
        role = MessageRole.USER,
        parts = listOf(UIMessagePart.Text(injection.prompt)),
        // 沿用被注入消息的时间戳：时间提示/占位符不会因为这条合成消息而认为「用户又说话了」。
        createdAt = target.createdAt,
        isSynthetic = true,
    )
    return toMutableList().also { it.add(index + 1, recallMessage) }
}
