package me.rerere.rikkahub.startup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WarmStartTimingTest {
    @Test
    fun `nothing is measured before the process has drawn content`() {
        val timing = WarmStartTiming()
        assertFalse(timing.beginWarmStart(1_000))
        assertNull(timing.takeSample(1_200))
    }

    @Test
    fun `each activity recreation produces its own sample`() {
        val timing = WarmStartTiming()
        timing.markProcessDrewContent()

        assertTrue(timing.beginWarmStart(1_000))
        assertEquals(180L, timing.takeSample(1_180))
        assertNull(timing.takeSample(1_200))

        assertTrue(timing.beginWarmStart(5_000))
        assertEquals(90L, timing.takeSample(5_090))
    }

    @Test
    fun `the latest start wins when the activity is recreated before drawing`() {
        val timing = WarmStartTiming()
        timing.markProcessDrewContent()

        assertTrue(timing.beginWarmStart(1_000))
        assertTrue(timing.beginWarmStart(1_400))
        assertEquals(100L, timing.takeSample(1_500))
    }

    @Test
    fun `invalid backward and oversized samples are dropped`() {
        val timing = WarmStartTiming()
        timing.markProcessDrewContent()

        assertTrue(timing.beginWarmStart(1_000))
        assertNull(timing.takeSample(1_000))
        assertNull(timing.takeSample(999))

        assertTrue(timing.beginWarmStart(2_000))
        assertNull(timing.takeSample(2_000 + 61_000))
        // 丢弃后标记已经清空，屏幕旋转再画一次也不会补记。
        assertNull(timing.takeSample(2_100))
    }

    @Test
    fun `negative uptime is ignored`() {
        val timing = WarmStartTiming()
        timing.markProcessDrewContent()

        assertFalse(timing.beginWarmStart(-1))
        assertNull(timing.takeSample(10))
    }
}
