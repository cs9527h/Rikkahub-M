package me.rerere.rikkahub.ui.hooks

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatComposerInsetDeltaTest {
    @Test
    fun `existing navigation bar height is baseline rather than additional keyboard travel`() {
        val tracker = ChatComposerInsetDelta()
        val effectiveFrames = listOf(24, 24, 40, 320, 40, 24, 24, 320, 24)
        val deltas = effectiveFrames.map { tracker.update(it, compensate = true) }
        assertEquals(listOf(0, 0, 16, 280, -280, -16, 0, 296, -296), deltas)
        assertEquals(0, deltas.sum())
    }

    @Test
    fun `recreated follower with already open keyboard does not jump`() {
        val tracker = ChatComposerInsetDelta()
        assertEquals(0, tracker.update(320, compensate = true))
        assertEquals(-296, tracker.update(24, compensate = true))
    }

    @Test
    fun `pinned or pending frames cannot replay after returning to follow mode`() {
        val tracker = ChatComposerInsetDelta()
        assertEquals(0, tracker.update(24, compensate = true))
        assertEquals(0, tracker.update(190, compensate = false))
        assertEquals(0, tracker.update(320, compensate = false))
        assertEquals(-20, tracker.update(300, compensate = true))
        assertEquals(-276, tracker.update(24, compensate = true))
    }

    @Test
    fun `zero system bar and final zero frame stay valid`() {
        val tracker = ChatComposerInsetDelta()
        assertEquals(0, tracker.update(0, compensate = true))
        assertEquals(320, tracker.update(320, compensate = true))
        assertEquals(-320, tracker.update(0, compensate = true))
    }
}
