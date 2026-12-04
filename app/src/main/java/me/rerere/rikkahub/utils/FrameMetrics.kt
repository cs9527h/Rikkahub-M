package me.rerere.rikkahub.utils

import android.view.Choreographer

/**
 * #638：前台帧耗时与掉帧采样。
 *
 * 只在 Activity 可见时挂一个 Choreographer 回调，暂停即摘除；采集总开关关闭时连回调都不挂。
 * 帧耗时按 1/60 降采样（见 [DiagnosticsMetrics.recordSampled]），掉帧只做一次计数，
 * 不会因为 120Hz 屏幕把上报体撑大。
 *
 * 只记数值：不记页面名、不记帧内容、不记 View 层级。
 */
internal object FrameMetrics {
    private var sampler: FrameTimingSampler? = null
    private var callback: Choreographer.FrameCallback? = null

    /** 主线程调用；重复调用是幂等的。 */
    fun start(refreshRateHz: Int) {
        if (!DiagnosticsMetrics.isCollecting()) return
        if (callback != null) return
        val choreographer = Choreographer.getInstance()
        val active = FrameTimingSampler(
            refreshRateHz = refreshRateHz,
            onFrame = { frameMs ->
                DiagnosticsMetrics.recordSampled(DiagnosticsMetrics.MetricId.FRAME_TIME_MS, frameMs)
            },
            onJank = { DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.JANK_COUNT) },
        )
        sampler = active
        val frameCallback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                // 关掉开关或已停止时不再续帧
                if (callback !== this) return
                active.onFrameTime(frameTimeNanos)
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
        callback = frameCallback
        choreographer.postFrameCallback(frameCallback)
    }

    /** 主线程调用；摘除回调并丢弃跨暂停的旧间隔。 */
    fun stop() {
        val frameCallback = callback
        callback = null
        if (frameCallback != null) Choreographer.getInstance().removeFrameCallback(frameCallback)
        sampler?.reset()
        sampler = null
    }

    internal fun isRunning(): Boolean = callback != null
}
