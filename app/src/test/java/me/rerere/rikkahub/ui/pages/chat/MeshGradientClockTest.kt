package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class MeshGradientClockTest {
    @Test
    fun `first frame on refocus or resume holds the frozen phase`() {
        val clock = MeshGradientClock()
        assertEquals(0L, clock.onFrame(100))
        assertEquals(50L, clock.onFrame(150))

        // Window loses focus and the Activity remains resumed.
        clock.startInterval()
        assertEquals(50L, clock.onFrame(3_000))
        assertEquals(75L, clock.onFrame(3_025))

        // Activity is paused and then resumes with a different frame epoch.
        clock.startInterval()
        assertEquals(75L, clock.onFrame(9_000))
        assertEquals(100L, clock.onFrame(9_025))
    }

    @Test
    fun `duplicate and out of order frames do not add time`() {
        val clock = MeshGradientClock()
        assertEquals(0L, clock.onFrame(500))
        assertEquals(0L, clock.onFrame(400))
        assertEquals(0L, clock.onFrame(500))
        assertEquals(15L, clock.onFrame(515))
    }

    @Test
    fun `reduced speed scales only time in the current interval`() {
        val clock = MeshGradientClock()
        assertEquals(0L, clock.onFrame(50, durationScale = 2f))
        assertEquals(25L, clock.onFrame(100, durationScale = 2f))
        clock.startInterval()
        assertEquals(25L, clock.onFrame(500, durationScale = 0.5f))
        assertEquals(75L, clock.onFrame(525, durationScale = 0.5f))
    }

    @Test
    fun `full joint cycles wrap at a continuous position for all blobs`() {
        val cycles = listOf(
            Triple(5_500, 20, 1.15f),
            Triple(7_000, 1, 1.0f),
            Triple(8_500, 10, 0.9f),
            Triple(6_200, 10, 1.1f),
        )
        for ((periodMillis, turns, verticalFrequency) in cycles) {
            val width = periodMillis * turns * 1_000_000L
            val lastPhase = meshGradientPhase(width - 1, periodMillis, turns)
            val nextPhase = meshGradientPhase(width, periodMillis, turns)
            assertEquals(sin(lastPhase), sin(nextPhase), 0.0001f)
            assertEquals(cos(lastPhase * verticalFrequency), cos(nextPhase * verticalFrequency), 0.0001f)
            val first = meshGradientPhase(1_234_000_000L, periodMillis, turns)
            assertEquals(first, meshGradientPhase(width * 1_000 + 1_234_000_000L, periodMillis, turns), 0f)
        }
    }
}
