package me.rerere.rikkahub.ui.pages.memory

import me.rerere.rikkahub.data.db.entity.MemoryRecallRecord
import me.rerere.rikkahub.data.model.MemoryFile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray

/**
 * 记忆中心「连续性」卡片的取数与统计。
 *
 * 卡片只回答三个问题：稳定的核心记忆有几条、最近聊过哪几段、上一轮到底带了什么。
 * 这里全部是纯函数：输入是页面已经拿到的 [MemoryFile] 列表、会话摘要和召回记录，
 * 不额外查库、不发请求，也不写任何状态。抽出来的另一个原因是它们可以被 JVM 直接测。
 */
internal enum class MemoryGroup(val label: String) {
    ABOUT("关于我"),
    PREFERENCE("喜好与习惯"),
    PEOPLE("重要的人"),
    GOAL("长期目标"),
    ONGOING("持续事项"),
    OTHER("其他"),
}

/** 记忆文件按路径归组；路径规则与记忆库的目录结构一致，改这里要先改数据层的目录约定。 */
internal fun memoryGroupOf(file: MemoryFile): MemoryGroup {
    val path = file.path
    return when {
        // 偏好文件固定在最前：它也在根目录下，先判断单段路径会把它算进「关于我」
        path == MemoryFile.PREFERENCES_PATH -> MemoryGroup.PREFERENCE
        path == MemoryFile.PROFILE_PATH || path.count { it == '/' } == 1 -> MemoryGroup.ABOUT
        path.startsWith("/people") -> MemoryGroup.PEOPLE
        path.startsWith("/areas") -> {
            val text = file.title + " " + file.description
            if (listOf("目标", "计划", "规划", "goal", "plan").any { it in text.lowercase() }) {
                MemoryGroup.GOAL
            } else {
                MemoryGroup.ONGOING
            }
        }
        else -> MemoryGroup.OTHER
    }
}

/**
 * 核心关系记忆的条数：只数聊天里会优先带上的三类——偏好、个人资料、进行中的事项。
 *
 * 「重要的人」和「其他」不计入：它们不是每轮都注入的核心层，算进来会让卡片上的数字
 * 和聊天实际带上的内容对不上。已删除的文件不参与统计。
 */
internal data class ContinuityCounts(
    val profile: Int = 0,
    val preferences: Int = 0,
    val ongoing: Int = 0,
) {
    val total: Int get() = profile + preferences + ongoing
    val hasAny: Boolean get() = total > 0
}

internal fun continuityCounts(files: List<MemoryFile>): ContinuityCounts {
    var profile = 0
    var preferences = 0
    var ongoing = 0
    files.forEach { file ->
        if (file.isDeleted) return@forEach
        when (memoryGroupOf(file)) {
            MemoryGroup.ABOUT -> profile++
            MemoryGroup.PREFERENCE -> preferences++
            MemoryGroup.GOAL, MemoryGroup.ONGOING -> ongoing++
            MemoryGroup.PEOPLE, MemoryGroup.OTHER -> Unit
        }
    }
    return ContinuityCounts(profile = profile, preferences = preferences, ongoing = ongoing)
}

/** 卡片上的一行会话：只有标题和最后活动时间，不带正文。 */
internal data class RecentSession(
    val conversationId: String,
    val title: String,
    val updatedAt: Long,
)

internal const val RECENT_SESSION_LIMIT = 3

/**
 * 最近几段会话：按最后活动时间倒序取前 [limit] 段。
 *
 * 没有标题的会话直接丢掉——那通常是刚点开、还没说过话的空对话，
 * 把它列出来只会让「近期衔接」看起来像坏掉的空列表。
 */
internal fun recentSessions(
    sessions: List<RecentSession>,
    limit: Int = RECENT_SESSION_LIMIT,
): List<RecentSession> {
    if (limit <= 0) return emptyList()
    return sessions
        .filter { it.title.isNotBlank() }
        .sortedWith(compareByDescending<RecentSession> { it.updatedAt }.thenBy { it.conversationId })
        .take(limit)
}

/** 上一轮召回的摘要：时间、找到几条、真正放进请求几条、估算 Token。 */
internal data class RecallSummary(
    val recordedAt: Long,
    val matched: Int,
    val injected: Int,
    val tokens: Int,
)

private val recallJson = Json { ignoreUnknownKeys = true }

/** 记录里的 matches / injected 是 JSON 数组字符串；解析失败按 0 条算，不因为一条旧记录让卡片崩掉。 */
internal fun recallItemCount(json: String): Int =
    runCatching { recallJson.parseToJsonElement(json).jsonArray.size }.getOrDefault(0)

internal fun recallSummary(record: MemoryRecallRecord?): RecallSummary? {
    if (record == null) return null
    return RecallSummary(
        recordedAt = record.recordedAt,
        matched = recallItemCount(record.matches),
        injected = recallItemCount(record.injected),
        tokens = record.tokens,
    )
}
