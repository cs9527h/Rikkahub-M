package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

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
) {
    /** 当前窗口第一条消息在完整会话里的下标。 */
    var start by mutableIntStateOf((initialCount - pageSize).coerceAtLeast(0))
        private set

    // 用户主动往上翻过之后，新消息到达时不再把窗口整体往后推，避免正在看的历史被抽走
    private var userExpanded = false

    /** 顶部「加载更早」占一行；所有 LazyColumn 下标都要加这个偏移。 */
    val topOffset: Int get() = if (start > 0) 1 else 0

    /** 跟随会话增长/缩短：没翻过历史时窗口贴着最新一页；条数变少时收回起点。 */
    fun sync(totalCount: Int, atBottom: Boolean = true) {
        val maxStart = (totalCount - pageSize).coerceAtLeast(0)
        // 回到列表底部就恢复跟随：否则用户只展开过一次历史，之后窗口永远停在旧起点，
        // 新消息不断追加，LazyColumn 的 Key 表会重新长到全量，窗口化失效。
        if (atBottom) userExpanded = false
        // 只有停在底部时才跟着最新消息推进窗口；正在翻历史时让窗口原地不动，
        // 新消息只是追加到窗口尾部，不会把用户正在看的那条抽走。
        if (!userExpanded && atBottom && maxStart > start) start = maxStart
        if (start > maxStart) start = maxStart
    }

    fun loadOlder(): Int {
        userExpanded = true
        val old = start
        start = (start - pageSize).coerceAtLeast(0)
        return old - start
    }

    /** 数据库刚把更早的一页拼到最前面，视口跳到这一页顶部。 */
    fun jumpToStart() {
        userExpanded = true
        start = 0
    }

    /** 数据库分页时从旧页向新页翻，不把中间未展示的页一次性塞进 LazyColumn。 */
    fun loadNewer(totalCount: Int) {
        userExpanded = true
        val maxStart = (totalCount - pageSize).coerceAtLeast(0)
        start = (start + pageSize).coerceAtMost(maxStart)
    }

    /** 窗口态补齐成全量后，如果用户没有主动翻历史，回到最新一页，避免突然停在最旧消息。 */
    fun completeHistory(totalCount: Int) {
        if (userExpanded) return
        start = (totalCount - pageSize).coerceAtLeast(0)
    }

    /** 保证全局下标落在窗口内；返回映射后的列表下标。 */
    fun ensureVisible(globalIndex: Int, totalCount: Int): Int {
        if (globalIndex in 0 until totalCount && globalIndex < start) {
            userExpanded = true
            start = ((globalIndex / pageSize) * pageSize).coerceAtLeast(0)
        }
        return localIndex(globalIndex)
    }

    fun localIndex(globalIndex: Int): Int = globalIndex - start + topOffset

    companion object {
        const val DEFAULT_PAGE_SIZE = 120
    }
}
