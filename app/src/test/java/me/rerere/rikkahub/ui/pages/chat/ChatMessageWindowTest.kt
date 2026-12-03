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

    // P0 回归：长会话发送消息时 ensureFullHistory 先把全量节点塞进 messageNodes，
    // 此时若渲染起点还读上一帧的 start（0），就会先画出整段会话最老的一页。
    @Test
    fun `growing from a partial page never renders the oldest nodes`() {
        // 首次打开只加载了最近一页时创建的窗口
        val window = ChatMessageWindowState(initialCount = 120)
        assertEquals(0, window.start)

        // 全量补齐发生在同一次组合里：起点必须立刻贴住尾部，不能停在 0
        assertEquals(380, window.visibleStart(500))
        assertEquals(500, window.visibleEnd(500))
        assertEquals(1, window.topOffsetFor(500))
        assertEquals(120, window.localIndexFor(499, 500))
    }

    @Test
    fun `appending after the full history rides the tail`() {
        val window = ChatMessageWindowState(initialCount = 120)
        window.sync(500)
        // 新消息追加后窗口跟着前进一行，锚点仍在最后一页
        assertEquals(381, window.visibleStart(501))
        assertEquals(501, window.visibleEnd(501))
        assertEquals(120, window.localIndexFor(500, 501))
    }

    @Test
    fun `generation finish trimming keeps the same messages on screen`() {
        val window = ChatMessageWindowState(initialCount = 500)
        assertEquals(380, window.visibleStart(500))
        // trimHistoryToRecent 把内存裁到最近 120 条
        window.sync(120)
        assertEquals(0, window.visibleStart(120))
        assertEquals(120, window.visibleEnd(120))
        assertEquals(0, window.topOffsetFor(120))
    }

    @Test
    fun `expanded window keeps the reading position while messages arrive`() {
        val window = ChatMessageWindowState(initialCount = 500)
        window.loadOlder()
        assertEquals(260, window.visibleStart(500))
        window.sync(501, atBottom = false)
        assertEquals(260, window.visibleStart(501))
        // 窗口长度不变，新消息只是追加在尾部之外
        assertEquals(380, window.visibleEnd(501))
    }
}
