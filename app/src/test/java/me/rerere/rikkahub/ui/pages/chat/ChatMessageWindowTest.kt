package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatMessageWindowTest {
    @Test
    fun `initial window keeps the latest page`() {
        val window = ChatMessageWindowState(initialCount = 300)
        assertEquals(180, window.start)
        assertEquals(1, window.topOffset)
        assertEquals(1, window.localIndex(180))
        assertEquals(121, window.localIndex(300))
    }

    @Test
    fun `short conversation has no load earlier offset`() {
        val window = ChatMessageWindowState(initialCount = 20)
        assertEquals(0, window.start)
        assertEquals(0, window.topOffset)
        assertEquals(19, window.localIndex(19))
    }

    @Test
    fun `loading older prepends a page and preserves anchor`() {
        val window = ChatMessageWindowState(initialCount = 300)
        assertEquals(120, window.loadOlder())
        assertEquals(60, window.start)
        assertEquals(121, window.localIndex(180))
        assertEquals(1, window.topOffset)
    }

    @Test
    fun `jumping far back pulls that page into the window`() {
        val window = ChatMessageWindowState(initialCount = 300)
        val local = window.ensureVisible(10, 300)
        assertEquals(0, window.start)
        assertEquals(0, window.topOffset)
        assertEquals(10, local)
    }

    @Test
    fun `window follows growth until user expands history`() {
        val window = ChatMessageWindowState(initialCount = 10)
        window.sync(300)
        assertEquals(180, window.start)
        window.loadOlder()
        window.sync(400)
        assertEquals(60, window.start)
    }

    @Test
    fun `five thousand messages only keep the latest page`() {
        val window = ChatMessageWindowState(initialCount = 5000)
        assertEquals(4880, window.start)
        val local = window.ensureVisible(4999, 5000)
        assertEquals(120, local)
        window.ensureVisible(0, 5000)
        assertEquals(0, window.start)
        assertEquals(0, window.topOffset)
    }

    @Test
    fun `shrinking conversation clamps window start`() {
        val window = ChatMessageWindowState(initialCount = 300)
        window.sync(50)
        assertEquals(0, window.start)
    }
}
