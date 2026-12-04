package me.rerere.rikkahub.utils

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Choreographer

/**
 * #638 主线程卡死（ANR 征兆）测量点。
 *
 * 这个进程里只允许**一个**采集点写同一个指标 id，否则同一份数据会被记两遍，
 * count/sum 翻倍、p50/p95 也会被两个不同采样率混在一起。历史遗留的重复采集：
 * - 帧耗时 / 掉帧：曾同时由本类（Choreographer 相邻帧间隔，30 帧采样）与
 *   [DiagnosticsRuntimeMetrics]（系统 FrameMetrics，60 帧采样）写入，口径不一致且重复计数；
 * - Java 堆 / Native 堆 / PSS：曾同时由本类（60s 一次）与 [DiagnosticsRuntimeMetrics]
 *   的进程快照（5 分钟一次 + 切后台补采）写入。
 *
 * 现在这两组指标只由 [DiagnosticsRuntimeMetrics] 采集；本类只保留它拿不到的那个信号：
 * 主线程 Choreographer 回调迟到 ≥5 秒（系统已经或即将弹 ANR，应用侧没有其它可靠回调）。
 *
 * 只写数值与固定错误码：没有页面名、消息数、进程名、堆栈或任何用户内容。
 */
internal object FrameAndMemoryMonitor {
    private const val ANR_STALL_MS = 5_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private var running = false
    private var lastFrameNanos = 0L

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            if (lastFrameNanos > 0) {
                val deltaMs = (frameTimeNanos - lastFrameNanos) / 1_000_000
                if (deltaMs >= ANR_STALL_MS) {
                    // 主线程被卡了 5 秒以上：要么系统已经在弹 ANR，要么刚从长时间阻塞里出来
                    DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.ANR_COUNT)
                    DiagnosticsMetrics.recordError(DiagnosticsMetrics.ErrorCode.ANR)
                }
            }
            lastFrameNanos = frameTimeNanos
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    /** 前台且诊断开启时调用。重复调用是幂等的。 */
    fun start(context: Context) {
        if (running || !Diagnostics.isEnabled(context)) return
        running = true
        lastFrameNanos = 0L
        mainHandler.post {
            if (running) Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    /** 诊断关闭或退到后台时调用：立即停止采样并撤掉回调。 */
    fun stop() {
        running = false
        lastFrameNanos = 0L
        mainHandler.removeCallbacksAndMessages(null)
        Choreographer.getInstance().removeFrameCallback(frameCallback)
    }
}
