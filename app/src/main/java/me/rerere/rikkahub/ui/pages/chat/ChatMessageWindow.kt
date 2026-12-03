package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

internal data class ChatMessageWindowRange(
    val start: Int,
    val endExclusive: Int,
    val topOffset: Int,
) {
    fun localIndex(index: Int): Int =
        if (index in start until endExclusive) index - start + topOffset else -1
}

/**
 * 长会话的消息窗口：只把最近 [pageSize] 条交给 LazyColumn，向上翻时再逐页扩。
 *
 * 万条消息一次性组合时，LazyColumn 虽然只测量可见项，但稳定 Key 表、分享/概览的
 * 全量 subList、以及每次流式输出触发的全列表重组都会线性变慢，最终表现为滚动掉帧
 * 甚至 ANR。窗口化把每帧要维护的 Key 数量限制在固定上限，同时保留完整会话数据，
 * 导出、分享、概览仍按全量索引工作。
 */
@Stable
class ChatMessageWindowState(
    initialCount: Int,
    val pageSize: Int = DEFAULT_PAGE_SIZE,
    historyStart: Int = 0,
) {
    // Stable across a DB prepend/full-history load: these offsets are in the conversation, not the
    // loaded suffix. Keep the projection synchronous so Compose never sees the wrong keys for a frame.
    private var absoluteStart by mutableIntStateOf(historyStart + (initialCount - pageSize).coerceAtLeast(0))
    private var currentHistoryStart by mutableIntStateOf(historyStart)
    private var currentCount = initialCount
    private var userExpanded = false

    val start: Int get() = absoluteStart - currentHistoryStart
    val topOffset: Int get() = if (absoluteStart > 0) 1 else 0
    internal val atLatestPage: Boolean get() = start + pageSize >= currentCount

    internal fun renderedRange(
        historyStart: Int,
        totalCount: Int,
        hasOlderHistory: Boolean,
        targetIndex: Int = -1,
    ): ChatMessageWindowRange {
        val maxStart = (totalCount - pageSize).coerceAtLeast(0)
        var windowStart = (absoluteStart - historyStart).coerceIn(0, maxStart)
        if (targetIndex in 0 until totalCount) {
            windowStart = when {
                targetIndex >= maxStart -> maxStart
                targetIndex !in windowStart until windowStart + pageSize -> (targetIndex / pageSize) * pageSize
                else -> windowStart
            }
        }
        return ChatMessageWindowRange(
            start = windowStart,
            endExclusive = (windowStart + pageSize).coerceAtMost(totalCount),
            topOffset = if (windowStart > 0 || hasOlderHistory) 1 else 0,
        )
    }

    fun sync(
        totalCount: Int,
        atBottom: Boolean = true,
        historyStart: Int = currentHistoryStart,
        targetIndex: Int = -1,
    ) {
        val range = renderedRange(historyStart, totalCount, historyStart > 0, targetIndex)
        if (atBottom) userExpanded = false
        currentHistoryStart = historyStart
        currentCount = totalCount
        absoluteStart = historyStart + if (targetIndex < 0 && !userExpanded && atBottom) {
            (totalCount - pageSize).coerceAtLeast(0)
        } else {
            range.start
        }
    }

    fun loadOlder(): Int {
        userExpanded = true
        val old = absoluteStart
        absoluteStart = (absoluteStart - pageSize).coerceAtLeast(currentHistoryStart)
        return old - absoluteStart
    }

    /** Database paging explicitly asks to show the newly fetched page, unlike background prepends. */
    fun jumpToStart(historyStart: Int = currentHistoryStart) {
        userExpanded = true
        absoluteStart = historyStart
    }

    fun loadNewer(totalCount: Int) {
        val maxStart = currentHistoryStart + (totalCount - pageSize).coerceAtLeast(0)
        userExpanded = true
        absoluteStart = (absoluteStart + pageSize).coerceAtMost(maxStart)
    }

    /** Bring a user-selected item into the window (overview, deep link, regenerate). */
    fun ensureVisible(globalIndex: Int, totalCount: Int, historyStart: Int = currentHistoryStart): Int {
        val original = renderedRange(historyStart, totalCount, historyStart > 0)
        if (globalIndex in 0 until totalCount && globalIndex !in original.start until original.endExclusive) {
            userExpanded = true
            val target = renderedRange(historyStart, totalCount, historyStart > 0, globalIndex)
            absoluteStart = historyStart + target.start
        }
        return renderedRange(historyStart, totalCount, historyStart > 0).localIndex(globalIndex)
    }

    fun localIndex(globalIndex: Int): Int = globalIndex - start + topOffset

    companion object {
        const val DEFAULT_PAGE_SIZE = 120
    }
}
