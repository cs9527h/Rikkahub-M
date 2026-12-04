package me.rerere.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #638：帧采样的判定口径。
 *
 * 锁住三件事，避免把设备抖动当成掉帧、或把真实卡顿吞掉：
 * 1. 60Hz 下两帧间隔 16.6ms 不算掉帧，超过两个刷新周期（>33ms）才算；
 * 2. 第一帧没有前一帧参照，不产生样本；
 * 3. 时间回拨与进程被挂起的超大间隔都不计入，防止一次后台停留污染分布。
 */
class FrameTimingSamplerTest {

    private fun sampler(
        hz: Int = 60,
        frames: MutableList<Long> = mutableListOf(),
        janks: MutableList<Unit> = mutableListOf(),
    ) = FrameTimingSampler(hz, onFrame = { frames += it }, onJank = { janks += Unit })

    @Test
    fun `normal frames are sampled but not counted as jank`() {
        val frames = mutableListOf<Long>()
        val janks = mutableListOf<Unit>()
        val s = sampler(frames = frames, janks = janks)

        var t = 1_000_000_000L
        s.onFrameTime(t) // 第一帧只做参照
        repeat(3) {
            t += 16_666_667L
            s.onFrameTime(t)
        }

        assertEquals(listOf(16L, 16L, 16L), frames)
        assertTrue(janks.isEmpty())
    }

    @Test
    fun `frames longer than two refresh periods count as one jank`() {
        val frames = mutableListOf<Long>()
        val janks = mutableListOf<Unit>()
        val s = sampler(frames = frames, janks = janks)

        s.onFrameTime(0)
        s.onFrameTime(50_000_000L) // 50ms > 33.3ms
        s.onFrameTime(100_000_000L) // 又 50ms

        assertEquals(listOf(50L, 50L), frames)
        assertEquals(2, janks.size)
    }

    @Test
    fun `120hz uses a tighter threshold`() {
        val janks = mutableListOf<Unit>()
        val s = sampler(hz = 120, janks = janks)

        s.onFrameTime(0)
        s.onFrameTime(20_000_000L) // 20ms > 16.6ms（两个 120Hz 周期）
        assertEquals(1, janks.size)
    }

    @Test
    fun `time going backwards and suspended gaps are ignored`() {
        val frames = mutableListOf<Long>()
        val janks = mutableListOf<Unit>()
        val s = sampler(frames = frames, janks = janks)

        s.onFrameTime(1_000_000_000L)
        s.onFrameTime(900_000_000L) // 回拨
        s.onFrameTime(9_000_000_000L) // 8 秒间隔：进程被挂起，不是掉帧
        s.reset()
        s.onFrameTime(20_000_000_000L) // reset 后第一帧仍是参照

        assertTrue(frames.isEmpty())
        assertTrue(janks.isEmpty())
    }
}
