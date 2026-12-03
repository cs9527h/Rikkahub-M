package me.rerere.rikkahub.startup

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstContentDrawTimingTest {
    @Test
    fun measuresFromOriginalApplicationStartAndDoesNotRearmAfterFirstDraw() {
        val timing = FirstContentDrawTiming()
        assertFalse(timing.isAwaitingDraw())
        assertNull(timing.takeSample(100))
        timing.markApplicationStart(100)
        timing.markApplicationStart(400)
        assertTrue(timing.isAwaitingDraw())
        assertEquals(400L, timing.takeSample(500))
        assertFalse(timing.isAwaitingDraw())
        timing.markApplicationStart(600)
        assertNull(timing.takeSample(800))
    }

    @Test
    fun acceptsThePositiveUpperBoundIncludingZeroUptimeStart() {
        val timing = FirstContentDrawTiming()
        timing.markApplicationStart(0)
        assertEquals(120_000L, timing.takeSample(120_000))
    }

    @Test
    fun rejectsNonPositiveAndLateFirstDrawsWithoutTreatingRecreationAsStartup() {
        for (firstDraw in listOf(99L, 100L, 120_101L)) {
            val timing = FirstContentDrawTiming()
            timing.markApplicationStart(100)
            assertNull(timing.takeSample(firstDraw))
            assertFalse(timing.isAwaitingDraw())
            assertNull(timing.takeSample(500))
        }
    }

    @Test
    fun racingCallbacksConsumeTheProcessMarkAtMostOnce() {
        val timing = FirstContentDrawTiming()
        timing.markApplicationStart(10)
        val pool = Executors.newFixedThreadPool(4)
        val gate = CountDownLatch(1)
        try {
            val racers = List(4) { pool.submit<Long?> { gate.await(); timing.takeSample(15) } }
            gate.countDown()
            assertEquals(listOf(5L), racers.mapNotNull { it.get(5, TimeUnit.SECONDS) })
        } finally {
            pool.shutdownNow()
        }
    }
}
