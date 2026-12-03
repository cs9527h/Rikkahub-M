package me.rerere.rikkahub.ui.components.ai

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundTaskElapsedClockTest {
    @Test
    fun idleSheetDoesNotSubscribeOrWakeOverTheSameMinute() = runTest {
        var unconditionalDelayedTicks = 0
        var gatedTicks = 0
        var foregroundCollected = false
        // Equivalent to the previous always-on 1 s delay loop, excluding initial display.
        val unconditional = backgroundScope.launch {
            collectBackgroundTaskElapsedClock(true, flowOf(true), { currentTime }) {
                if (it > 0) unconditionalDelayedTicks++
            }
        }
        collectBackgroundTaskElapsedClock(false, flow {
            foregroundCollected = true
            emit(true)
        }, { currentTime }) { gatedTicks++ }

        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(60, unconditionalDelayedTicks)
        assertEquals(0, gatedTicks)
        assertFalse(foregroundCollected)
        unconditional.cancelAndJoin()
    }

    @Test
    fun backgroundPausesTheClockAndForegroundRefreshesImmediately() = runTest {
        val foreground = MutableStateFlow(false)
        val ticks = mutableListOf<Long>()
        val running = backgroundScope.launch {
            collectBackgroundTaskElapsedClock(true, foreground, { currentTime }) { ticks += it }
        }

        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(emptyList<Long>(), ticks)

        foreground.value = true
        runCurrent()
        assertEquals(listOf(5_000L), ticks)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(listOf(5_000L, 6_000L), ticks)

        foreground.value = false
        runCurrent()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(listOf(5_000L, 6_000L), ticks)

        foreground.value = true
        runCurrent()
        assertEquals(listOf(5_000L, 6_000L, 66_000L), ticks)
        running.cancelAndJoin()
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(listOf(5_000L, 6_000L, 66_000L), ticks)
    }
}
