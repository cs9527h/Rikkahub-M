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
    // ---- RM-002：窗口页 ↔ 全量历史 的坐标系换算 ----

    @Test
    fun `switching from latest page to full history keeps the latest page`() {
        // 进入万条会话：只加载最近一页，全局 9880..10000，本地起点 0
        val window = ChatMessageWindowState(initialCount = 120)
        window.rebaseHistory(historyStart = 9_880, totalCount = 120)
        assertEquals(0, window.start)

        // 发送前 ensureFullHistory 把数组换成全量：同一个本地 0 会指到最早一页
        window.rebaseHistory(historyStart = 0, totalCount = 10_000)
        assertEquals(9_880, window.start)

        window.sync(10_001, atBottom = true)
        assertEquals(120, 10_001 - window.start)
    }

    @Test
    fun `trimming back to a page after generation keeps the same messages`() {
        val window = ChatMessageWindowState(initialCount = 120)
        window.rebaseHistory(historyStart = 9_880, totalCount = 120)
        window.rebaseHistory(historyStart = 0, totalCount = 10_001)
        window.sync(10_001, atBottom = true)
        assertEquals(9_881, window.start)

        // 生成结束裁回最近一页：historyStart 变成 9881，本地起点必须回到 0，不能留在 9881
        window.rebaseHistory(historyStart = 9_881, totalCount = 120)
        assertEquals(0, window.start)
        // The cropped database suffix still shows the Load Earlier row.
        assertEquals(120, window.localIndex(119))
    }

    @Test
    fun `rebase keeps the reading position when history is prepended`() {
        val window = ChatMessageWindowState(initialCount = 120)
        window.rebaseHistory(historyStart = 9_880, totalCount = 120)
        // 数据库把更早一页（120 条）拼到前面：全局 9760..10000，用户正在看的还是窗口第一条
        window.rebaseHistory(historyStart = 9_760, totalCount = 240)
        assertEquals(120, window.start)
        assertEquals(9_880, 9_760 + window.start)
    }

    @Test
    fun `load older click lands on the newly prepended page`() {
        val window = ChatMessageWindowState(initialCount = 120)
        window.rebaseHistory(historyStart = 9_880, totalCount = 120)
        window.jumpToStart()
        window.rebaseHistory(historyStart = 9_760, totalCount = 240)
        assertEquals(0, window.start)
    }

    @Test
    fun `hundred message conversation never rebases below zero`() {
        val window = ChatMessageWindowState(initialCount = 100)
        window.rebaseHistory(historyStart = 0, totalCount = 100)
        window.rebaseHistory(historyStart = 0, totalCount = 101)
        window.sync(101, atBottom = true)
        assertEquals(0, window.start)
        assertEquals(100, window.localIndex(100))
    }

    @Test
    fun `thousand message conversation follows streaming without leaving the last page`() {
        val window = ChatMessageWindowState(initialCount = 120)
        window.rebaseHistory(historyStart = 0, totalCount = 1_000)
        window.sync(1_000, atBottom = true)
        assertEquals(880, window.start)
        repeat(300) { window.sync(1_001 + it, atBottom = true) }
        assertEquals(120, 1_300 - window.start)
    }

    @Test
    fun `reading history is not dragged to bottom by a new message`() {
        val window = ChatMessageWindowState(initialCount = 120)
        window.rebaseHistory(historyStart = 0, totalCount = 10_000)
        window.sync(10_000, atBottom = true)
        window.ensureVisible(4_000, 10_000)
        val reading = window.start
        // 用户不在底部：新消息只追加，窗口不能被抽回最新一页
        window.sync(10_001, atBottom = false)
        assertEquals(reading, window.start)
    }


    @Test fun databaseSuffixCountsTheLoadEarlierRowWithoutALocalOffset() {
        for (count in listOf(10_000, 20_000)) {
            val window = ChatMessageWindowState(120)
            window.rebaseHistory(count - 120, 120)
            assertEquals(0, window.start)
            assertEquals(1, window.topOffset)
            assertEquals(119, window.localIndex(118))
        }
    }

    @Test fun sendingWhileReadingAnOlderPageMakesTheForwardAnchorRenderable() {
        for (count in listOf(10_000, 20_000)) {
            val window = ChatMessageWindowState(count)
            window.loadOlder()
            window.sync(count + 1, atBottom = false)
            assertEquals(120, window.ensureVisible(count, count + 1))
            assertEquals(count - 119, window.start)
        }
    }

    @Test fun revealingAnAlreadyRebasedDatabasePageDoesNotResetTheNextFullRefill() {
        val window = ChatMessageWindowState(120)
        window.rebaseHistory(19_880, 120)
        // The database state can reach composition before the paging coroutine resumes.
        window.rebaseHistory(19_760, 240)
        assertEquals(120, window.start)
        assertEquals(1, window.showPrependedPage(19_880, 19_760, 120))
        window.sync(240, atBottom = false)
        assertEquals(0, window.start)
        window.rebaseHistory(0, 20_000)
        assertEquals(19_760, window.start)
    }

    @Test fun anUncommittedOrUnrelatedHistoryReplacementCannotRevealAPage() {
        val window = ChatMessageWindowState(120)
        window.rebaseHistory(19_880, 120)
        assertEquals(null, window.showPrependedPage(19_880, 19_760, 120))
        window.rebaseHistory(0, 20_000)
        assertEquals(null, window.showPrependedPage(19_880, 0, -1))
        assertEquals(19_880, window.start)
    }

    @Test fun previewJumpUsesArrayLocalIndexInWindowedConversation() {
        // 概览（ChatListPreview）给出的轮次下标是 messageNodes 的数组下标：窗口态下 0 就是
        // 已加载这一页的第一条，而不是会话全局下标。旧代码把它和 historyStart 比较，
        // 10000 条会话里 0..119 全部小于 9880，点击概览卡片静默无反应。
        val window = ChatMessageWindowState(120)
        window.rebaseHistory(historyStart = 9_880, totalCount = 120, hasOlderHistory = true)
        assertEquals(0, window.start)
        assertEquals(1, window.topOffset)

        // 数组下标 100 远小于 historyStart，但它确实是已加载消息，必须返回可滚动下标。
        assertEquals(101, window.jumpTarget(100, 120))
        // 窗口本身不能因为数组下标被挪走。
        assertEquals(0, window.start)
        // 越界下标仍然拒绝，避免滚到不存在的行。
        assertEquals(null, window.jumpTarget(120, 120))
    }

    @Test fun explicitJumpPausesFollowingEvenWithinTheCurrentlyRenderedPage() {
        for (count in listOf(100, 1_000, 10_000, 20_000)) {
            val window = ChatMessageWindowState(count)
            val target = window.start + 3
            val readingStart = window.start
            assertEquals(window.coordinates(count).arrayToLazy(target), window.jumpTarget(target, count))

            val grownCount = count + window.pageSize
            window.sync(grownCount)
            assertEquals("reading page at size $count", readingStart, window.start)
            window.resumeFollowing()
            window.sync(grownCount)
            assertEquals("following page at size $count", grownCount - window.pageSize, window.start)
        }
    }
}
