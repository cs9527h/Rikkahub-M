package me.rerere.rikkahub.ui.pages.mediacreation

import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MediaProgressElapsedTest {
    @Test
    fun `inactive collector causes no clock reads and resume immediately catches up`() = runTest {
        val started = Instant.parse("2026-01-01T00:00:00Z")
        var reads = 0
        val ticker = mediaProgressElapsedTicker(started) {
            reads++
            started.plusMillis(testScheduler.currentTime)
        }

        advanceTimeBy(8_000)
        assertEquals(0, reads)

        val elapsed = mutableListOf<Long>()
        val collecting = launch { ticker.collect { elapsed += it } }
        runCurrent()
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(listOf(8L, 9L, 10L), elapsed)

        collecting.cancelAndJoin()
        advanceTimeBy(30_000)
        assertEquals(3, reads)
        assertEquals(listOf(8L, 9L, 10L), elapsed)

        assertEquals(40L, ticker.first())
        advanceTimeBy(20_000)
        assertEquals(4, reads)
    }

    @Test
    fun `future timestamps and sub-second durations are clamped or rounded down`() {
        val started = Instant.parse("2026-01-01T00:00:00Z")
        assertEquals(0L, mediaProgressElapsedSeconds(started, started.minusMillis(1)))
        assertEquals(0L, mediaProgressElapsedSeconds(started, started.plusMillis(999)))
        assertEquals(1L, mediaProgressElapsedSeconds(started, started.plusMillis(1_999)))
    }
}
