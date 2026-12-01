package me.rerere.rikkahub.data.ai.memory

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.prompts.buildRecallDataPrompt
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.repository.memoryId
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
}

/** 一轮聊天最终会注入请求的记忆上下文；[prompt] 是追加到最新用户消息末尾的那段文本。 */
internal class RecallInjection(
    /** 这次读的是哪个记忆库：助手独立的，还是 useGlobalMemory 打开的全局库 */
    val scope: String,
    val prompt: String,
    /** 命中的记忆路径，带工具的模型会看到这份清单 */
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
): RecallInjection? {
    if (!assistant.enableMemory) return null
    val scope = assistant.memoryId
    val clock = TimeSource.Monotonic.markNow()
    val recall = store.search(scope, query)
    // 偏好每轮都算相关，放不放得下由下面的字符预算决定
    val preferences = store.file(scope, MemoryFile.PREFERENCES_PATH)?.takeUnless { it.isOutdated }
    val excerpts = recallExcerpts(
        listOfNotNull(preferences) + recall.files.filter { it.path != preferences?.path },
        maxChars = 2 * assistant.memoryRecallTokenBudget.coerceIn(500, 4_000),
    )
    // 没有可注入的数据时返回 null；带工具模型的稳定规则由 ChatRequestFactory 放进系统提示词，
    // 不能靠每轮伪造一条空召回占位。
    if (excerpts.isEmpty() && recall.files.isEmpty()) return null
    return RecallInjection(
        scope = scope,
        prompt = buildRecallDataPrompt(excerpts, recall.files.map { it.path }, hasTools),
        matches = recall.files.map { it.path },
        excerpts = excerpts,
        elapsedMillis = clock.elapsedNow().inWholeMilliseconds,
        query = recall.query.take(200),
        considered = recall.considered,
        filtered = recall.filtered,
        broad = recall.broad,
        filterReasons = recall.filterReasons,
    )
}

/**
 * 把召回文本接到最新一条用户消息后面，而不是系统消息里。
 *
 * 记忆检索结果随问题变化；放进系统消息会把整段历史前缀改掉，所有按前缀工作的缓存都失效。
 * 接在最后一条用户消息上，系统消息和之前的历史保持逐字不变，只让本轮新增内容变化。
 *
 * [injection] 为 null 时原样返回同一个列表——关掉记忆的会话不该看到任何多出来的东西。
 */
internal fun List<UIMessage>.withRecallInjection(
    injection: RecallInjection?,
    latestUserId: Uuid? = null,
): List<UIMessage> {
    if (injection == null) return this
    val index = when {
        latestUserId != null -> indexOfLast { it.id == latestUserId }
        else -> indexOfLast { it.role == MessageRole.USER && !it.isNoticeOnly }
    }
    if (index < 0) {
        // 理论上最新用户消息不会缺席；真的没有时宁可保留召回，也不能悄悄丢掉。
        return listOf(UIMessage.system(injection.prompt).copy(isSynthetic = true)) + this
    }
    val target = this[index]
    return toMutableList().also {
        it[index] = target.copy(parts = target.parts + UIMessagePart.Text("\n\n" + injection.prompt))
    }
}
