package me.rerere.rikkahub.utils

import android.content.Context
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.view.Choreographer

/**
 * #638 的帧与内存测量点。
 *
 * 只在前台、且诊断开关打开时采样，全部是粗粒度聚合：
 * - 帧耗时：Choreographer 相邻帧间隔，超过 2 帧预算记为一次掉帧；
 * - ANR 征兆：主线程回调迟到的距离（> 5s 记一次；真正的 ANR 往往已被系统杀掉，看不到）；
 * - 内存：Java 堆 / Native 堆 / PSS 三个档位，60 秒一次。
 *
 * 不上报任何内容：没有页面名、消息数、进程名或堆栈。所有数值走 [DiagnosticsMetrics] 的
 * 有界直方图，单批数据量固定。
 */
internal object FrameAndMemoryMonitor {
    private const val FRAME_BUDGET_MS = 16.67
    private const val JANK_FRAME_MS = FRAME_BUDGET_MS * 2
    private const val ANR_STALL_MS = 5_000L
    private const val MEMORY_SAMPLE_INTERVAL_MS = 60_000L
    /** 每 30 帧记一个帧耗时样本：既能看出长帧，又不会让直方图被每秒 60 个值灌满。 */
    private const val FRAME_SAMPLE_EVERY = 30

    private val mainHandler = Handler(Looper.getMainLooper())
    private var running = false
    private var lastFrameNanos = 0L
    private var frameTick = 0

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
                frameTick++
                if (frameTick % FRAME_SAMPLE_EVERY == 0) {
                    DiagnosticsMetrics.record(
                        DiagnosticsMetrics.MetricId.FRAME_TIME_MS,
                        deltaMs.coerceAtMost(10_000L),
                    )
                    if (deltaMs >= JANK_FRAME_MS) {
                        DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.JANK_COUNT)
                    }
                }
            }
            lastFrameNanos = frameTimeNanos
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private val memorySampler = object : Runnable {
        override fun run() {
            if (!running) return
            sampleMemory()
            mainHandler.postDelayed(this, MEMORY_SAMPLE_INTERVAL_MS)
        }
    }

    /** 前台且诊断开启时调用。重复调用是幂等的。 */
    fun start(context: Context) {
        if (running || !Diagnostics.isEnabled(context)) return
        running = true
        lastFrameNanos = 0L
        frameTick = 0
        mainHandler.post {
            if (running) Choreographer.getInstance().postFrameCallback(frameCallback)
        }
        mainHandler.post(memorySampler)
    }

    /** 诊断关闭或退到后台时调用：立即停止采样并撤掉所有回调。 */
    fun stop() {
        running = false
        lastFrameNanos = 0L
        mainHandler.removeCallbacksAndMessages(null)
        Choreographer.getInstance().removeFrameCallback(frameCallback)
    }

    private fun sampleMemory() {
        val runtime = Runtime.getRuntime()
        val javaKb = (runtime.totalMemory() - runtime.freeMemory()) / 1024
        DiagnosticsMetrics.record(DiagnosticsMetrics.MetricId.HEAP_JAVA_KB, javaKb.coerceAtMost(16L * 1024 * 1024))
        val nativeKb = Debug.getNativeHeapAllocatedSize() / 1024
        DiagnosticsMetrics.record(DiagnosticsMetrics.MetricId.HEAP_NATIVE_KB, nativeKb.coerceAtMost(16L * 1024 * 1024))
        runCatching {
            val info = Debug.MemoryInfo()
            Debug.getMemoryInfo(info)
            val pssKb = info.totalPss.toLong()
            if (pssKb > 0) {
                DiagnosticsMetrics.record(DiagnosticsMetrics.MetricId.PSS_KB, pssKb.coerceAtMost(64L * 1024 * 1024))
            }
        }
    }
}
