package me.rerere.rikkahub.startup

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * #638 `STARTUP_WARM_MS`：进程已经在内存里，Activity 重新创建到首帧可见的耗时。
 *
 * 为什么不复用 [FirstContentDrawTiming]：冷启动的起点是 `Application.onCreate`，一次进程只该有一个
 * 采样；热启动每次 Activity 重建都要重新计时，而且必须能反复取。两者共用状态会互相吃掉对方的标记。
 *
 * 只统计「本进程已经画过内容」之后的启动：首屏还没出来就重建，是冷启动的抖动，归 `startup_cold_ms`。
 */
internal class WarmStartTiming {
    private val processDrewContent = AtomicBoolean(false)
    private val startedAt = AtomicLong(UNMARKED)

    /** 冷启动首个采样的记账点；之后所有 Activity 启动都算热启动。 */
    fun markProcessDrewContent() {
        processDrewContent.set(true)
    }

    /**
     * 在 `Activity.onCreate` 调用。返回 true 表示这次启动会单独产出一次热启动采样。
     * 同时只保留最近一次未取样的标记，避免 Activity 反复重建时叠加。
     */
    fun beginWarmStart(uptimeMillis: Long): Boolean {
        if (!processDrewContent.get() || uptimeMillis < 0L) return false
        startedAt.set(uptimeMillis)
        return true
    }

    /** 首帧可见时取值；无效、倒退或超长的样本一律丢弃，且取过就清空。 */
    fun takeSample(drawnAtUptimeMillis: Long): Long? {
        val start = startedAt.getAndSet(UNMARKED)
        if (start < 0L || drawnAtUptimeMillis <= start) return null
        return (drawnAtUptimeMillis - start).takeIf { it <= MAX_SAMPLE_MILLIS }
    }

    private companion object {
        const val UNMARKED = -1L
        const val MAX_SAMPLE_MILLIS = 60_000L
    }
}
