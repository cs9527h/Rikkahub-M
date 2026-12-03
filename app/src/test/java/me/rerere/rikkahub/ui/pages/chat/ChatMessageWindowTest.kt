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
        // 展开历史后用户不在底部，新消息不能把窗口抽回最新一页
        window.sync(400, atBottom = false)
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

    @Test
    fun `returning to bottom resumes following after history was expanded`() {
        val window = ChatMessageWindowState(initialCount = 300)
        window.loadOlder()
        assertEquals(60, window.start)

        // 用户回到底部后新消息到达：窗口必须重新贴住最新一页，
        // 否则每次只追加、起点不动，列表会重新增长到全量。
        window.sync(301, atBottom = true)
        assertEquals(181, window.start)
        assertEquals(120, 301 - window.start)
    }

    @Test
    fun `expanded window stays put while reading history`() {
        val window = ChatMessageWindowState(initialCount = 300)
        window.loadOlder()
        window.sync(301, atBottom = false)
        assertEquals(60, window.start)
    }

    @Test
    fun `shrinking conversation clamps an expanded window`() {
        val window = ChatMessageWindowState(initialCount = 300)
        window.ensureVisible(10, 300)
        assertEquals(0, window.start)
        window.sync(80, atBottom = false)
        assertEquals(0, window.start)
        assertEquals(79, window.start + window.localIndex(79))
    }

    @Test
    fun `edit and regenerate keep the same node visible`() {
        val window = ChatMessageWindowState(initialCount = 500)
        val target = 250
        val local = window.ensureVisible(target, 500)
        assertEquals(target, window.start + local - window.topOffset)
        // 节点内容变化不会改变总数；重新生成时锚点仍应映射到同一个全局节点
        window.sync(500, atBottom = false)
        assertEquals(target, window.start + window.localIndex(target) - window.topOffset)
    }

    @Test
    fun `window stays bounded after reading history and returning to bottom`() {
        val window = ChatMessageWindowState(initialCount = 10_000)
        window.ensureVisible(0, 10_000)
        assertEquals(0, window.start)

        repeat(500) { step ->
            window.sync(10_001 + step, atBottom = true)
        }
        // 始终只保留一页；否则每次新消息都追加，Key 表会重新长到万条。
        assertEquals(120, 10_500 - window.start)
    }

    @Test
    fun `suffix to full history never presents the oldest page before synchronization`() {
        for (size in listOf(10_000, 20_000)) {
            val page = 120
            val historyStart = size - page
            val window = ChatMessageWindowState(page, historyStart = historyStart)
            val suffix = window.renderedRange(historyStart, page, hasOlderHistory = true)
            assertEquals(ChatMessageWindowRange(0, page, 1), suffix)
            assertEquals(120, suffix.localIndex(119))

            // ConversationSession publishes this independently, before it appends the next user.
            val backfill = window.renderedRange(0, size, hasOlderHistory = false)
            assertEquals(ChatMessageWindowRange(historyStart, size, 1), backfill)
            assertEquals(size - 1, backfill.start + backfill.localIndex(size - 1) - backfill.topOffset)

            val user = window.renderedRange(0, size + 1, hasOlderHistory = false, targetIndex = size)
            assertEquals(ChatMessageWindowRange(historyStart + 1, size + 1, 1), user)
            val streamed = window.renderedRange(0, size + 2, hasOlderHistory = false, targetIndex = size)
            assertEquals(ChatMessageWindowRange(historyStart + 2, size + 2, 1), streamed)
            assertEquals(119, streamed.localIndex(size))
            assertEquals(120, streamed.localIndex(size + 1))
            assertEquals(-1, streamed.localIndex(0))
            assertEquals(-1, streamed.localIndex(size + 2))
        }
    }

    @Test
    fun `prepended history and streamed messages do not move an older manual page`() {
        val size = 20_000
        val origin = size - 2 * 120
        val window = ChatMessageWindowState(240, historyStart = origin)
        window.loadOlder()
        // New 120 rows arrive in front of an established, manually expanded page.
        val prepended = window.renderedRange(origin - 120, 360, hasOlderHistory = true)
        assertEquals(origin, origin - 120 + prepended.start)
        assertEquals(1, prepended.localIndex(120))
        window.sync(360, atBottom = false, historyStart = origin - 120)
        val expanded = window.renderedRange(0, size + 2, hasOlderHistory = false)
        assertEquals(ChatMessageWindowRange(origin, origin + 120, 1), expanded)
    }
}
