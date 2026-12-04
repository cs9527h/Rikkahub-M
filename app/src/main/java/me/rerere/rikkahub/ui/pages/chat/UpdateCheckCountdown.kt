package me.rerere.rikkahub.ui.pages.chat

import kotlinx.coroutines.delay

/**
 * RM-007：抽屉里「停用更新检查」还剩多久的倒计时。
 *
 * 旧实现是 `while (true) { delay(minOf(remaining, 1h)) }`，挂在 Composition 上就能一直跑：
 * 应用切到后台、界面不可见时 Composition 不会被销毁，这个循环照旧每小时醒一次，
 * 只为把「更新检查是否可用」这个纯 UI 标志重新算一遍。
 *
 * 现在调用方按生命周期起停：不可见就不进这个函数，重新可见时立刻补一次，
 * 期间零唤醒。倒计时本身仍然是「最多 1 次/小时」——真正需要它的只有用户看着抽屉的时候。
 *
 * 纯挂起函数，不持有 Compose 状态；JVM 单测用虚拟时间直接数唤醒次数。
 */
internal suspend fun runUpdateCheckCountdown(
    disabledUntil: Long,
    now: () -> Long = System::currentTimeMillis,
    maxSleepMillis: Long = MAX_COUNTDOWN_SLEEP_MS,
    onEnabled: (Boolean) -> Unit,
) {
    require(maxSleepMillis > 0) { "maxSleepMillis must be positive: $maxSleepMillis" }
    while (true) {
        val remaining = disabledUntil - now()
        // 停用到期后不必再等：更新检查立刻可用，之后这个倒计时就没有活了
        onEnabled(remaining <= 0)
        if (remaining <= 0) return
        delay(minOf(remaining, maxSleepMillis))
    }
}

/** 一小时的封顶唤醒：定期复核时钟（用户可能改了系统时间），比按原始剩余时间睡更稳。 */
internal const val MAX_COUNTDOWN_SLEEP_MS = 60L * 60 * 1_000L
