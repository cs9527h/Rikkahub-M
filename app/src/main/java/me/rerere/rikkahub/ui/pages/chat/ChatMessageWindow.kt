package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
    /** 当前窗口首条消息在已加载 messageNodes 数组中的下标。 */
    var start by mutableIntStateOf((initialCount - pageSize).coerceAtLeast(0))
        private set

    internal var followingLatest by mutableStateOf(true)
        private set

    internal fun pauseFollowing() {
        followingLatest = false
    }

    internal fun resumeFollowing() {
        followingLatest = true
    }

    /**
     * 当前 [start] 所在数组的全局起点，等于会话的 `historyStart`。
     *
     * 会话里的 messageNodes 会被整体换掉：进入长会话时只加载最近一页（historyStart=9880），
     * 发送前 [me.rerere.rikkahub.service.ConversationSession.ensureFullHistory] 又会把它换成
     * 全量（historyStart=0）。同一个 [start] 在这两种坐标系里指向完全不同的消息，
     * 必须跟着换算，否则窗口会停在「全量的第 0 条」，也就是最早的历史页。
     */
    private var historyStartBase = 0
    private var hasOlderHistory by mutableStateOf(false)

    /** 用户点了“加载更早”，下一次 rebase 必须落在新页开头，而不是平移回旧位置。 */
    private var resetToStart = false

    /** 顶部「加载更早」占一行；所有 LazyColumn 下标都要加这个偏移。 */
    val topOffset: Int get() = if (start > 0 || hasOlderHistory) 1 else 0

    /**
     * 把窗口从旧坐标系平移到新的 [historyStart]，保持当前窗口对应的全局位置不变。
     *
     * 10000 条会话：窗口页 (historyStart=9880, start=0) → 全量 (historyStart=0, total=10001)
     * 换算成 start=9880；生成结束裁回一页时再换回 0。两次都必须落在「最近一页」，
     * 而不是 0（最早一页）或越界。
     */
    fun rebaseHistory(historyStart: Int, totalCount: Int, hasOlderHistory: Boolean = historyStart > 0) {
        if (this.hasOlderHistory != hasOlderHistory) this.hasOlderHistory = hasOlderHistory
        val maxStart = (totalCount - pageSize).coerceAtLeast(0)
        if (historyStart == historyStartBase) {
            // 同一坐标系里数组也可能变短（恢复、清理或某个路径丢掉了 transient 的 historyStart，
            // 把全量换成了只有一页）。这时旧 start 会落在数组之外：ChatList 把 start 截到 size 后
            // subList(size, size) 是空列表，整段会话直接渲染成空白。起点必须始终落在有效范围内。
            start = start.coerceIn(0, maxStart)
            return
        }
        if (resetToStart) {
            // 用户刚点了“加载更早”，数据库把新一页拼到了前面：窗口就落在新页开头，
            // 不能按旧全局位置平移回原来那一页。
            resetToStart = false
            historyStartBase = historyStart
            start = 0
            return
        }
        val globalStart = historyStartBase + start
        historyStartBase = historyStart
        start = (globalStart - historyStart).coerceIn(0, maxStart)
    }

    /** A single follow preference applies to a refill, append and explicit jump. */
    fun sync(totalCount: Int, atBottom: Boolean = followingLatest) {
        val maxStart = (totalCount - pageSize).coerceAtLeast(0)
        followingLatest = atBottom
        start = if (atBottom) maxStart else start.coerceAtMost(maxStart)
    }

    fun loadOlder(): Int {
        pauseFollowing()
        val old = start
        start = (start - pageSize).coerceAtLeast(0)
        return old - start
    }

    /** 数据库刚把更早的一页拼到最前面，视口跳到这一页顶部。 */
    fun jumpToStart() {
        pauseFollowing()
        resetToStart = true
        start = 0
    }

    /** Reveal a database prepend that has already been rebased by ChatList. */
    internal fun showPrependedPage(
        previousHistoryStart: Int,
        newHistoryStart: Int,
        prependedCount: Int,
    ): Int? {
        if (historyStartBase != newHistoryStart || newHistoryStart >= previousHistoryStart ||
            prependedCount !in 1..pageSize
        ) {
            return null
        }
        pauseFollowing()
        resetToStart = false
        start = 0
        return topOffset
    }

    /** 数据库分页时从旧页向新页翻，不把中间未展示的页一次性塞进 LazyColumn。 */
    fun loadNewer(totalCount: Int) {
        pauseFollowing()
        val maxStart = (totalCount - pageSize).coerceAtLeast(0)
        start = (start + pageSize).coerceAtMost(maxStart)
    }

    /**
     * 保证数组下标 [arrayIndex] 落在窗口内；返回映射后的 LazyColumn 行号。
     *
     * 入参是 `messageNodes` 的数组局部下标（不是会话全局下标）；全局 ↔ 数组 ↔ 行号的
     * 换算统一走 [coordinates] 产出的 [ChatWindowCoordinates]，不要在这里手写减法。
     */
    fun ensureVisible(arrayIndex: Int, totalCount: Int): Int {
        if (arrayIndex in 0 until totalCount && arrayIndex !in start until start + pageSize) {
            val maxStart = (totalCount - pageSize).coerceAtLeast(0)
            start = ((arrayIndex / pageSize) * pageSize).coerceAtMost(maxStart)
        }
        return localIndex(arrayIndex)
    }

    /** 数组下标 → LazyColumn 行号；换算规则与 [ChatWindowCoordinates.arrayToLazy] 保持一致。 */
    fun localIndex(arrayIndex: Int): Int = arrayIndex - start + topOffset

    /**
     * 概览/搜索跳转的目标列表下标。
     *
     * [arrayIndex] 是 `messageNodes` 的数组下标：窗口态下从 0 开始，只有全量态才恰好等于
     * 会话全局下标。能否跳转只取决于它是否落在已加载的数组里，不能拿它和 `historyStart`
     * 比较——长会话窗口态下 0..119 全部小于 9880，那样会让概览点击静默失效。
     */
    fun jumpTarget(arrayIndex: Int, totalCount: Int): Int? {
        if (arrayIndex !in 0 until totalCount) return null
        pauseFollowing()
        ensureVisible(arrayIndex, totalCount)
        return coordinates(totalCount).arrayToLazy(arrayIndex).takeIf { it >= 0 }
    }

    /**
     * 当前窗口在三个坐标系里的唯一映射快照。锚点、概览、跳转等所有需要换算下标的地方
     * 都从这里取，不另存一份 start/offset 拷贝。
     */
    internal fun coordinates(totalCount: Int): ChatWindowCoordinates {
        val boundedStart = start.coerceAtMost(totalCount)
        val end = (boundedStart + pageSize).coerceAtMost(totalCount)
        return ChatWindowCoordinates(
            historyStart = historyStartBase,
            start = boundedStart,
            topOffset = topOffset,
            endExclusive = end,
        )
    }

    companion object {
        const val DEFAULT_PAGE_SIZE = 120
    }
}
