package me.rerere.rikkahub.utils

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.FrameMetrics
import android.view.Window
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.rerere.rikkahub.utils.DiagnosticsMetrics.MetricId

/**
 * #638 运行期指标的采集点：帧耗时/掉帧、JVM/Native 堆、PSS、CPU、后台唤醒。
 *
 * 口径与边界：
 * - 只写 [DiagnosticsMetrics] 的白名单指标，数值型，不含页面名、会话 id、机型或任何正文；
 * - 帧耗时按 [FRAME_SAMPLE_EVERY] 帧降采样，进程健康按固定间隔采样，采样本身不抢主线程；
 * - 全部聚合在内存里，进程被杀即丢，不落盘、不排队、失败不重试。
 *
 * 这里**不**采集 ANR：Android 没有给应用侧可靠的 ANR 回调，靠看门狗猜出来的次数不能算真实指标，
 * 因此 [MetricId.ANR_COUNT] 仍无生产采集点（见 docs/audit/2026-12-04-rm638-diagnostics.md）。
 */
object DiagnosticsRuntimeMetrics {

    /** 高基频帧回调的降采样间隔：60 帧（约 1 秒）记一次。 */
    const val FRAME_SAMPLE_EVERY = 60

    /** 一帧超过 32ms（60Hz 两帧预算）记为掉帧，与 Android 的 jank 口径接近。 */
    const val JANK_FRAME_NS = 32_000_000L

    /** 进程健康采样间隔：5 分钟一次，不影响冷启动，也不至于把 /proc 读成热点。 */
    const val PROCESS_SAMPLE_INTERVAL_MS = 5 * 60_000L

    fun isJank(totalDurationNs: Long): Boolean = totalDurationNs >= JANK_FRAME_NS

    /** 一次进程健康快照；单位与协议一致：堆/PSS 用 KB，CPU 用 ms。 */
    data class ProcessSnapshot(
        val javaHeapKb: Long,
        val nativeHeapKb: Long,
        val pssKb: Long,
        val cpuMs: Long,
    )

    /** CPU 是进程启动至今的累计值，只有相邻两次采样的差值才是「本窗口用了多少 CPU」。 */
    fun cpuDeltaMs(current: ProcessSnapshot, previous: ProcessSnapshot?): Long? {
        if (previous == null) return null
        return (current.cpuMs - previous.cpuMs).coerceAtLeast(0)
    }

    /** 把一次快照写进白名单指标。CPU 差值缺失（首次采样）时只记堆与 PSS。 */
    fun recordSnapshot(snapshot: ProcessSnapshot, previous: ProcessSnapshot?) {
        DiagnosticsMetrics.record(MetricId.HEAP_JAVA_KB, snapshot.javaHeapKb)
        DiagnosticsMetrics.record(MetricId.HEAP_NATIVE_KB, snapshot.nativeHeapKb)
        DiagnosticsMetrics.record(MetricId.PSS_KB, snapshot.pssKb)
        cpuDeltaMs(snapshot, previous)?.let { DiagnosticsMetrics.record(MetricId.CPU_TIME_MS, it) }
    }

    /** 读取本进程的堆、PSS 与累计 CPU 时间；读失败时返回 null，不上报猜测值。 */
    fun sampleProcess(): ProcessSnapshot? = runCatching {
        val runtime = Runtime.getRuntime()
        val javaHeapKb = (runtime.totalMemory() - runtime.freeMemory()) / 1024
        val nativeHeapKb = Debug.getNativeHeapAllocatedSize() / 1024
        val memoryInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(memoryInfo)
        ProcessSnapshot(
            javaHeapKb = javaHeapKb.coerceAtLeast(0),
            nativeHeapKb = nativeHeapKb.coerceAtLeast(0),
            pssKb = memoryInfo.totalPss.toLong().coerceAtLeast(0),
            cpuMs = Process.getElapsedCpuTime().coerceAtLeast(0),
        )
    }.getOrNull()

    /**
     * 每次快照都与上一次比较，把 CPU 差值变成「本窗口耗时」。
     * 采样线程只有一条，用 @Synchronized 保证两次采样不会交错。
     */
    @Synchronized
    fun sampleAndRecord() {
        val current = sampleProcess() ?: return
        recordSnapshot(current, lastSnapshot)
        lastSnapshot = current
    }

    private var lastSnapshot: ProcessSnapshot? = null

    /**
     * 后台唤醒的唯一计数入口：应用不可见时启动前台服务或后台 Worker 才算一次；
     * 用户正在用的时候启动不算。前台服务与 Worker 都走这里，避免同一次唤醒被两边各记一次。
     */
    fun onBackgroundWorkStarted() {
        // Worker 在后台线程调用：只读一个 volatile 标记，不去碰 LifecycleRegistry（有主线程断言）
        if (appVisible) return
        DiagnosticsMetrics.increment(MetricId.BG_WAKEUP_COUNT)
    }

    /** 应用是否处于前台（STARTED 及以上）。只在主线程的 lifecycle 回调里写。 */
    @Volatile
    private var appVisible = false

    /**
     * 进程健康采样循环。由 Application 在首帧后启动，跟随进程生命周期，不做任何持久化调度。
     */
    fun startProcessSampling(scope: CoroutineScope, intervalMs: Long = PROCESS_SAMPLE_INTERVAL_MS) {
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(intervalMs)
                // 关闭采集后不再读 /proc；重新打开时下一轮自然恢复
                if (!DiagnosticsMetrics.isCollecting()) continue
                runCatching { sampleAndRecord() }
            }
        }
    }

    /**
     * 帧耗时监听：每帧回调都在独立 HandlerThread 上，主线程只负责把 listener 挂到 window。
     */
    class FrameTimingMonitor : Application.ActivityLifecycleCallbacks {
        private val thread by lazy {
            HandlerThread("rm-frame-metrics").apply { start() }
        }
        private val handler by lazy { Handler(thread.looper) }

        private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val totalNs = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            if (isJank(totalNs)) DiagnosticsMetrics.increment(MetricId.JANK_COUNT)
            DiagnosticsMetrics.recordSampled(
                MetricId.FRAME_TIME_MS,
                totalNs / 1_000_000,
                FRAME_SAMPLE_EVERY,
            )
        }

        override fun onActivityResumed(activity: Activity) {
            // 采集总开关关闭时连监听都不挂：不能一边说「已关闭」一边还在每帧回调里做计算
            if (!DiagnosticsMetrics.isCollecting()) return
            runCatching { activity.window.addOnFrameMetricsAvailableListener(listener, handler) }
        }

        override fun onActivityPaused(activity: Activity) {
            runCatching { activity.window.removeOnFrameMetricsAvailableListener(listener) }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    /** 把帧监听与后台/前台切换采样挂到 Application 上；重复调用无副作用。 */
    fun install(context: Context) {
        val app = context.applicationContext as? Application ?: return
        if (installed) return
        installed = true
        runCatching { app.registerActivityLifecycleCallbacks(FrameTimingMonitor()) }
        runCatching {
            ProcessLifecycleOwner.get().lifecycle.addObserver(
                object : androidx.lifecycle.DefaultLifecycleObserver {
                    override fun onStart(owner: androidx.lifecycle.LifecycleOwner) {
                        appVisible = true
                    }

                    override fun onStop(owner: androidx.lifecycle.LifecycleOwner) {
                        appVisible = false
                        // 切后台时补一次快照：进程随时可能被冻结，等不到下一个 5 分钟。
                        if (!DiagnosticsMetrics.isCollecting()) return
                        runCatching { sampleAndRecord() }
                    }
                }
            )
        }
    }

    private var installed = false
}
