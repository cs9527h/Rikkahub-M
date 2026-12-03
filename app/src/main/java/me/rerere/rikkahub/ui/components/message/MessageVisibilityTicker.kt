package me.rerere.rikkahub.ui.components.message

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * RM-007：只在界面可见时运行的高频定时器。
 *
 * 根因：思考耗时和工具耗时的显示各自用 `while (isActive) { delay(100); ... }` 无限循环。
 * Compose 的 composition 在应用切到后台时并不会被销毁，这两个循环会继续每 100ms
 * 唤醒一次线程、改状态、触发重组——用户看不到界面，电却一直在耗。同类的后台任务
 * 日志轮询已在 #413 里改成「不可见就停」。
 *
 * 语义：
 * - [running] 为 false 时什么也不做（任务已经结束，耗时是定值）；
 * - 可见期间先立即刷新一次，再按 [intervalMillis] 周期刷新；
 * - 不可见期间不唤醒，重新可见时立刻补一次，显示的时间不会落后。
 *
 * 纯挂起函数、不持有 Compose 状态，JVM 单测用虚拟时间直接验证唤醒次数。
 */
internal suspend fun runTickerWhileVisible(
    running: Boolean,
    visible: Flow<Boolean>,
    intervalMillis: Long,
    onTick: () -> Unit,
) {
    if (!running) return
    require(intervalMillis > 0) { "intervalMillis must be positive: $intervalMillis" }
    visible.distinctUntilChanged().collectLatest { isVisible ->
        if (!isVisible) return@collectLatest
        // 回到前台时先补一次当前时间，避免显示停在离开那一刻
        onTick()
        while (true) {
            delay(intervalMillis)
            onTick()
        }
    }
}
