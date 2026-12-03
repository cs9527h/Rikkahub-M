package me.rerere.rikkahub.ui.components.message

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-007：耗时显示的高频定时器只在界面可见时唤醒。
 *
 * 这里用虚拟时间量化「后台还在跑多少个定时器」：
 * 隐藏 60 秒期间，100ms 的循环一次都不该触发（旧实现会触发 600 次）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MessageVisibilityTickerTest {
    @Test
    fun `ticker pauses while the screen is not visible and catches up on return`() = runTest {
        val visible = MutableStateFlow(true)
        val ticks = mutableListOf<Long>()
        backgroundScope.launch {
            runTickerWhileVisible(
                running = true,
                visible = visible,
                intervalMillis = 100,
            ) { ticks += currentTime }
        }
        runCurrent()
        assertEquals(listOf(0L), ticks)

        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf(0L, 100L, 200L, 300L), ticks)

        visible.value = false
        runCurrent()
        advanceTimeBy(60_000)
        runCurrent()
        // 隐藏期间零唤醒：旧实现会再多 600 次
        assertEquals(listOf(0L, 100L, 200L, 300L), ticks)

        visible.value = true
        runCurrent()
        assertEquals(60_300L, ticks.last())
        advanceTimeBy(100)
        runCurrent()
        assertEquals(60_400L, ticks.last())
    }

    @Test
    fun `finished work never starts a ticker`() = runTest {
        val visible = MutableStateFlow(true)
        val ticks = mutableListOf<Long>()
        backgroundScope.launch {
            runTickerWhileVisible(running = false, visible = visible, intervalMillis = 100) {
                ticks += currentTime
            }
        }
        runCurrent()
        advanceTimeBy(10_000)
        runCurrent()
        assertTrue(ticks.isEmpty())
    }

    @Test
    fun `ticker stays quiet when it starts hidden`() = runTest {
        val visible = MutableStateFlow(false)
        val ticks = mutableListOf<Long>()
        backgroundScope.launch {
            runTickerWhileVisible(running = true, visible = visible, intervalMillis = 100) {
                ticks += currentTime
            }
        }
        runCurrent()
        advanceTimeBy(30_000)
        runCurrent()
        assertTrue(ticks.isEmpty())

        visible.value = true
        runCurrent()
        advanceTimeBy(200)
        runCurrent()
        assertEquals(30_000L, ticks.first())
        assertEquals(3, ticks.size)
    }
}
