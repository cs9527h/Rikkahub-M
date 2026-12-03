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

    /**
     * 渲染用的窗口起点。未展开历史时永远贴住最新一页，[start] 只作为持久化的基准值。
     *
     * 之前窗口只靠 [sync] 在 LaunchedEffect 里推进，而 LaunchedEffect 要等这一帧组合结束才跑：
     * 长会话发送消息时 ensureFullHistory 先把 500 条塞进 messageNodes，组合时 [start] 还是
     * 上一帧的 0，于是先算出 0..119 —— 也就是整段会话最老的一页 —— 并真的画了一帧，
     * 用户看到的就是「发送后突然跳回很早的历史」。起点必须由当前条数在组合期直接算出。
     */
    fun visibleStart(totalCount: Int): Int {
        val maxStart = (totalCount - pageSize).coerceAtLeast(0)
        return if (userExpanded) start.coerceAtMost(maxStart) else maxStart
    }

    fun visibleEnd(totalCount: Int): Int =
        (visibleStart(totalCount) + pageSize).coerceAtMost(totalCount)

    fun topOffsetFor(totalCount: Int): Int = if (visibleStart(totalCount) > 0) 1 else 0

    /** 跟随会话增长/缩短：没翻过历史时窗口贴着最新一页；条数变少时收回起点。 */
    fun sync(totalCount: Int, atBottom: Boolean = true) {
        val maxStart = (totalCount - pageSize).coerceAtLeast(0)
        // 回到列表底部就恢复跟随：否则用户只展开过一次历史，之后窗口永远停在旧起点，
        // 新消息不断追加，LazyColumn 的 Key 表会重新长到全量，窗口化失效。
        if (atBottom) userExpanded = false
        // 展开过历史时让 [start] 原地不动，新消息只是追加到窗口尾部，不会把用户正在看的那条抽走。
        start = if (userExpanded) start.coerceAtMost(maxStart) else maxStart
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
        if (globalIndex in 0 until totalCount && globalIndex < visibleStart(totalCount)) {
            userExpanded = true
            start = ((globalIndex / pageSize) * pageSize).coerceAtLeast(0)
        }
        return localIndexFor(globalIndex, totalCount)
    }

    fun localIndex(globalIndex: Int): Int = globalIndex - start + topOffset

    /** 与当前渲染窗口一致的全局下标 → LazyColumn 下标。 */
    fun localIndexFor(globalIndex: Int, totalCount: Int): Int =
        globalIndex - visibleStart(totalCount) + topOffsetFor(totalCount)

    companion object {
        const val DEFAULT_PAGE_SIZE = 120
    }
}
