package me.rerere.rikkahub.ui.components.ai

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

@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundTaskLogRefreshTest {
    @Test fun runningLogStopsPollingWhileHiddenAndRefreshesImmediatelyOnReturn() = runTest {
        val visible = MutableStateFlow(true)
        val refreshedAt = mutableListOf<Long>()
        backgroundScope.launch {
            collectBackgroundTaskLog(running = true, visible = visible) { refreshedAt += currentTime }
        }
        runCurrent()
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(listOf(0L, 1_000L), refreshedAt)

        visible.value = false
        runCurrent()
        advanceTimeBy(60_000)
        runCurrent()
        // Previous unconditional 1-second polling would have attempted 60 more log reads.
        assertEquals(listOf(0L, 1_000L), refreshedAt)

        visible.value = true
        runCurrent()
        assertEquals(listOf(0L, 1_000L, 61_000L), refreshedAt)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(62_000L, refreshedAt.last())
    }

    @Test fun terminalLogReadsOnceWhenItBecomesVisibleAfterFinishingInBackground() = runTest {
        val visible = MutableStateFlow(false)
        val refreshedAt = mutableListOf<Long>()
        backgroundScope.launch {
            collectBackgroundTaskLog(running = false, visible = visible) { refreshedAt += currentTime }
        }
        runCurrent()
        advanceTimeBy(10_000)
        runCurrent()
        assertTrue(refreshedAt.isEmpty())
        visible.value = true
        runCurrent()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(listOf(10_000L), refreshedAt)
    }
}
