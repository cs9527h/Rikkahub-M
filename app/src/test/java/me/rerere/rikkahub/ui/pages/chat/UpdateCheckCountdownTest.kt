package me.rerere.rikkahub.ui.pages.chat

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-007：抽屉里「停用更新检查」的倒计时只在界面可见时跑。
 *
 * 旧实现是一个挂在 Composition 上的 `while (true) { delay(minOf(remaining, 1h)) }`：
 * 应用切到后台后 Composition 不会销毁，它会继续每小时醒一次，只为重算一个纯 UI 标志。
 * 这里用虚拟时间把「后台 7 天」摊开数唤醒次数（旧实现 168 次，现在 0 次）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UpdateCheckCountdownTest {
    @Test
    fun `countdown wakes at most hourly while visible and stops once the window ends`() = runTest {
        val disabledUntil = 7L * 24 * 60 * 60 * 1_000
        val states = mutableListOf<Boolean>()
        backgroundScope.launch {
            runUpdateCheckCountdown(disabledUntil, now = { currentTime }) { states += it }
        }
        runCurrent()
        assertEquals(listOf(false), states)

        advanceTimeBy(60 * 60 * 1_000L)
        runCurrent()
        // 一小时后复核一次，仍然是停用状态
        assertEquals(listOf(false, false), states)

        advanceTimeBy(disabledUntil - currentTime)
        runCurrent()
        // 到期这一轮把标志翻成 true 并退出：不再有后续唤醒
        assertEquals(true, states.last())
        val ticksAtEnd = states.size

        advanceTimeBy(24 * 60 * 60 * 1_000L)
        runCurrent()
        assertEquals("到期后不应再有唤醒", ticksAtEnd, states.size)
    }

    @Test
    fun `already expired window reports enabled without sleeping`() = runTest {
        val states = mutableListOf<Boolean>()
        backgroundScope.launch {
            runUpdateCheckCountdown(disabledUntil = -1, now = { currentTime }) { states += it }
        }
        runCurrent()
        advanceTimeBy(10 * 60 * 60 * 1_000L)
        runCurrent()
        assertEquals(listOf(true), states)
    }

    /**
     * 调用方按生命周期起停：不可见就不启动这个协程。以「7 天后台」为例，旧实现是 168 次唤醒，
     * 现在一次也没有；回到前台立刻补算并给出当前状态。
     */
    @Test
    fun `backgrounded countdown causes no wakeups and catches up on return`() = runTest {
        val disabledUntil = 7L * 24 * 60 * 60 * 1_000
        val states = mutableListOf<Boolean>()
        var job: kotlinx.coroutines.Job? = null

        fun setVisible(visible: Boolean) {
            if (!visible) {
                job?.cancel()
                job = null
                return
            }
            job = launch {
                runUpdateCheckCountdown(disabledUntil, now = { currentTime }) { states += it }
            }
        }

        setVisible(false)
        runCurrent()
        advanceTimeBy(7L * 24 * 60 * 60 * 1_000 - 60 * 60 * 1_000L)
        runCurrent()
        assertTrue("后台期间不应有任何唤醒", states.isEmpty())

        setVisible(true)
        runCurrent()
        assertEquals("回到前台立刻补算", listOf(false), states)

        // 剩下的时间不足一小时：一次唤醒后到期
        advanceTimeBy(60 * 60 * 1_000L)
        runCurrent()
        assertEquals(listOf(false, true), states)
        job?.cancel()
    }
}
