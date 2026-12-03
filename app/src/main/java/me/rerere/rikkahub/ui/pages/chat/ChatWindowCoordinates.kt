package me.rerere.rikkahub.ui.pages.chat

/**
 * 长会话窗口的唯一坐标映射表。
 *
 * 同一批消息在三个坐标系里有三个下标，历史上它们散落在 [ChatMessageWindowState] 与
 * [ChatScrollAnchorState] 两份私有字段里，各自维护一份拷贝，换数组时很容易漂移：
 *
 *  - **全局下标（global）**：在完整会话里的位置，范围 `0 until historyTotal`；
 *  - **数组下标（array）**：在当前已加载的 `messageNodes` 列表里的位置，窗口态从 0 开始；
 *  - **LazyColumn 下标（lazy）**：交给 [androidx.compose.foundation.lazy.LazyColumn] 的行号，
 *    顶部「加载更早」表头占一行，需要加 [topOffset]。
 *
 * 换算关系（加载数组的全局起点是 [historyStart]，窗口在数组里的起点是 [start]）：
 *
 *  - global = historyStart + array
 *  - lazy   = array - start + topOffset
 *
 * 这个不可变快照由 [ChatMessageWindowState.coordinates] 产出，锚点、概览、跳转等所有需要
 * 换算下标的地方都必须走这里的方法，不允许再自行用 `index - start` 手写减法，也不允许
 * 把数组下标直接和 `historyStart` 比较。
 */
internal data class ChatWindowCoordinates(
    /** 已加载数组第一条消息在完整会话里的全局下标（等于会话的 `historyStart`）。 */
    val historyStart: Int,
    /** 窗口第一条消息在已加载数组里的下标（数组局部，不是全局下标）。 */
    val start: Int,
    /** 顶部「加载更早」表头占的 LazyColumn 行数；消息行号都要加这个偏移。 */
    val topOffset: Int,
    /** 窗口在已加载数组里的排他右端。 */
    val endExclusive: Int,
) {
    /** 数组下标 → 全局下标。 */
    fun arrayToGlobal(arrayIndex: Int): Int = historyStart + arrayIndex

    /** 全局下标 → 数组下标；目标未加载时返回负数。 */
    fun globalToArray(globalIndex: Int): Int = globalIndex - historyStart

    /** 数组下标是否落在当前渲染窗口内。 */
    fun containsArray(arrayIndex: Int): Boolean = arrayIndex in start until endExclusive

    /** 全局下标是否落在当前已加载数组内。 */
    fun containsGlobal(globalIndex: Int): Boolean =
        globalIndex in historyStart until historyStart + (endExclusive - start)

    /** 数组下标 → LazyColumn 行号；不在窗口内返回 -1。 */
    fun arrayToLazy(arrayIndex: Int): Int =
        if (containsArray(arrayIndex)) arrayIndex - start + topOffset else -1

    /** 全局下标 → LazyColumn 行号；未加载或不在窗口内返回 -1。 */
    fun globalToLazy(globalIndex: Int): Int = arrayToLazy(globalToArray(globalIndex))

    companion object {
        /** 列表尚未组合时的空映射：任何下标都解析不到行号。 */
        val Empty = ChatWindowCoordinates(historyStart = 0, start = 0, topOffset = 0, endExclusive = 0)
    }
}
