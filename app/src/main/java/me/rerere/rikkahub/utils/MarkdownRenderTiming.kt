package me.rerere.rikkahub.utils

import android.os.SystemClock

/**
 * #638 `MARKDOWN_RENDER_MS`：一次 Markdown 块的「解析 + 组合 + 首次布局」耗时。
 *
 * 口径与边界（避免上一轮那种「包一层测到的是别的东西」）：
 * - 起点在组合开始（`remember(content)`），终点在 `onGloballyPositioned` 第一次回调（节点已放置 = 布局完成），
 *   拿到的是用户真正等的那段时间，而不是纯解析或纯重组；
 * - 只测 256B..64KiB 的文档：几行的小片和几百 KB 的长文分布完全不同，混在一起 p95 没有意义；
 *   超出区间的不记录，而不是记一个「截断后的假值」；
 * - **关闭诊断时零开销**：`begin` 先看采集开关，关闭时连时钟都不读（调用方传进来的 `collecting` 也是先判后读）；
 * - **同一份文档只记一次**：`finish` 按 **(内容 hash, 起点纳秒)** 组合去重——只按起点会漏掉
 *   「同一时刻开始渲染的两份不同文档」，只按 hash 会把同一文档的两次真实渲染合并成一次。
 *   重组/滚动导致 `onGloballyPositioned` 反复触发时，同一次渲染只落一个样本。
 *
 * 不上报任何内容：没有正文、没有标题、没有块类型，只有毫秒数。
 */
object MarkdownRenderTiming {
    /** 没有测量（未开启诊断、流式输出中或文档超出测量区间）。 */
    const val NO_TOKEN = 0L

    const val MIN_CHARS = 256
    const val MAX_CHARS = 64 * 1024

    /** 记住最近若干次已上报的起点，用来给重复的回调去重；有界，不随会话增长。 */
    private const val MAX_RECENT_TOKENS = 8

    fun shouldMeasure(charCount: Int): Boolean = charCount in MIN_CHARS..MAX_CHARS

    /**
     * 开始测量。[collecting] 由调用方从热路径传入，保证开关关闭时连 [nowNanos] 都不执行。
     */
    fun begin(
        charCount: Int,
        contentHash: Int = 0,
        collecting: Boolean = DiagnosticsMetrics.isCollecting(),
        nowNanos: () -> Long = { SystemClock.elapsedRealtimeNanos() },
    ): Long {
        if (!collecting || !shouldMeasure(charCount)) return NO_TOKEN
        val startedAt = nowNanos()
        return if (startedAt > 0L) startedAt else NO_TOKEN
    }

    /**
     * 结束测量并记录一个样本。
     *
     * @return true 表示这次真的记录了一个新样本；false 表示 token 无效、采集已关闭，或这次渲染已经记过
     */
    @Synchronized
    fun finish(
        token: Long,
        contentHash: Int = 0,
        nowNanos: () -> Long = { SystemClock.elapsedRealtimeNanos() },
    ): Boolean {
        if (token == NO_TOKEN || !DiagnosticsMetrics.isCollecting()) return false
        // 去重键必须同时包含内容 hash 与起点：同一时刻开始的两份不同文档不能互相吞掉
        val key = contentHash.toLong() shl 40 or (token and MASK_40)
        if (key in recentRenders) return false
        if (recentRenders.size >= MAX_RECENT_TOKENS) recentRenders.removeFirst()
        recentRenders.addLast(key)
        val elapsedMs = ((nowNanos() - token) / 1_000_000L).coerceAtLeast(0L)
        DiagnosticsMetrics.record(DiagnosticsMetrics.MetricId.MARKDOWN_RENDER_MS, elapsedMs)
        return true
    }

    /** 起点纳秒超过 40 位也没关系：只用于去重，不用它算耗时（耗时仍用原始 token）。 */
    private const val MASK_40 = (1L shl 40) - 1

    private val recentRenders = ArrayDeque<Long>()

    @Synchronized
    internal fun resetRecentTokens() {
        recentRenders.clear()
    }
}
