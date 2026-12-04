package me.rerere.rikkahub.utils

/**
 * #638：帧耗时与掉帧的判定逻辑（纯函数式，便于 JVM 单测）。
 *
 * 真正的 Choreographer 采样在 [FrameMetrics]；这里只管「两帧间隔算不算掉帧」与
 * 「怎么换算成毫秒」，不依赖 Android，避免把设备行为写进不可单测的 Activity 代码。
 */
internal class FrameTimingSampler(
    refreshRateHz: Int,
    private val onFrame: (frameMs: Long) -> Unit,
    private val onJank: () -> Unit,
) {
    /** 掉帧阈值：超过两个刷新周期算一次掉帧（一帧的正常波动不算）。 */
    private val jankThresholdNanos: Long = (2_000_000_000.0 / refreshRateHz.coerceIn(30, 240)).toLong()

    private var lastFrameNanos = 0L
    private var hasLast = false

    fun onFrameTime(frameTimeNanos: Long) {
        if (!hasLast) {
            lastFrameNanos = frameTimeNanos
            hasLast = true
            return
        }
        val delta = frameTimeNanos - lastFrameNanos
        lastFrameNanos = frameTimeNanos
        // 时间回拨、重复回调或跨进程挂起的巨大间隔都不当成一帧
        if (delta <= 0 || delta > MAX_PLAUSIBLE_FRAME_NANOS) return
        onFrame(delta / 1_000_000)
        if (delta > jankThresholdNanos) onJank()
    }

    fun reset() {
        lastFrameNanos = 0L
        hasLast = false
    }

    private companion object {
        /** 单帧超过 5 秒基本是进程被挂起或调试器暂停，不是用户看到的掉帧。 */
        const val MAX_PLAUSIBLE_FRAME_NANOS = 5_000_000_000L
    }
}
