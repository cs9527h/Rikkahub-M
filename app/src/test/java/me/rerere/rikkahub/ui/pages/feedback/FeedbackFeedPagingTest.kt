package me.rerere.rikkahub.ui.pages.feedback

import me.rerere.rikkahub.data.feedback.Announcement
import me.rerere.rikkahub.data.feedback.FeedbackItem
import me.rerere.rikkahub.data.feedback.PublicFeedbackItem
import me.rerere.rikkahub.data.feedback.PublicFeedResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 反馈中心分页状态机的 JVM 契约测试。
 *
 * 纯函数、无协程、无 Android 依赖：锁住「重复 key 闪退」「末页仍骗点击」
 * 「旧响应写回新查询」「失败丢数据」「三个信息流切片互相污染」等回归。
 */
class FeedbackFeedPagingTest {

    private fun item(id: String, pinned: Boolean = false, cursor: Long? = id.hashCode().toLong()) =
        PublicFeedbackItem(publicId = id, excerpt = "反馈正文 $id", pinned = pinned, cursor = cursor)

    private fun page(items: List<PublicFeedbackItem>, hasMore: Boolean? = null, next: Long? = null) =
        PublicFeedResponse(items = items, hasMore = hasMore, nextCursor = next)

    // 1. 空结果：首屏空列表，不显示加载更多，不进入可加载态。
    @Test
    fun `empty first result shows empty state and cannot load more`() {
        val begun = PublicFeedState().begin(reset = true)!!
        val after = begun.applyResult(Result.success(page(emptyList())), reset = true, requestId = begun.requestId)

        assertTrue(after.items.isEmpty())
        assertFalse(after.hasMore)
        assertNull(after.cursor)
        assertFalse(after.canLoadMore)
        assertNull(after.begin(reset = false))
    }

    // 2. 单条：不满页即末页，隐藏加载更多。
    @Test
    fun `single item short page hides load more`() {
        val state = PublicFeedState()
        val begun = state.begin(reset = true)!!
        val after = begun.applyResult(Result.success(page(listOf(item("ONLY")))), reset = true, requestId = begun.requestId)

        assertFalse(after.hasMore)
        assertFalse(after.canLoadMore)
        assertNull(after.begin(reset = false))
        assertEquals(listOf("ONLY"), after.items.map { it.publicId })
    }

    // 3. 多页：满页认为还有下一页，第二页不满即结束，合并后无重复无遗漏。
    @Test
    fun `multi page merges every row exactly once`() {
        val first = PublicFeedState()
        val begun1 = first.begin(reset = true)!!
        val p1 = begun1.applyResult(
            Result.success(page((1..20).map { item("A$it") }, hasMore = true, next = 20L)),
            reset = true,
            requestId = begun1.requestId,
        )
        assertTrue(p1.hasMore)

        val begun2 = p1.begin(reset = false)!!
        val p2 = begun2.applyResult(
            Result.success(page(listOf(item("B1")), hasMore = false, next = 1L)),
            reset = false,
            requestId = begun2.requestId,
        )

        assertEquals(21, p2.items.size)
        assertEquals(21, p2.items.map { it.publicId }.toSet().size)
        assertFalse(p2.hasMore)
        assertNull(p2.begin(reset = false))
    }

    // 4. 末页：服务端显式 has_more=false 时即使满页也停止分页。
    @Test
    fun `server has_more false stops paging on a full page`() {
        val state = PublicFeedState()
        val begun = state.begin(reset = true)!!
        val after = begun.applyResult(
            Result.success(page((1..20).map { item("A$it") }, hasMore = false, next = 20L)),
            reset = true,
            requestId = begun.requestId,
        )
        assertFalse(after.hasMore)
        assertNull(after.begin(reset = false))
    }

    // 5. 跨页重复 ID：合并按 publicId 去重，不产生第二条同 key。
    @Test
    fun `duplicate id across pages is deduped instead of crashing`() {
        val state = PublicFeedState()
        val begun1 = state.begin(reset = true)!!
        val p1 = begun1.applyResult(
            Result.success(page(listOf(item("A"), item("B")), hasMore = true, next = 2L)),
            reset = true,
            requestId = begun1.requestId,
        )
        val begun2 = p1.begin(reset = false)!!
        val p2 = begun2.applyResult(
            Result.success(page(listOf(item("A"), item("C")), hasMore = false, next = 1L)),
            reset = false,
            requestId = begun2.requestId,
        )

        assertEquals(listOf("A", "B", "C"), p2.items.map { it.publicId })
        assertEquals(3, p2.items.map { it.publicId }.toSet().size)
    }

    // 6. 置顶项跨页被旧服务端重复回灌：同样去重，key 保持唯一。
    @Test
    fun `pinned item repeated by an old server is deduplicated`() {
        val state = PublicFeedState()
        val begun1 = state.begin(reset = true)!!
        val p1 = begun1.applyResult(
            Result.success(page(listOf(item("PIN", pinned = true), item("B")), hasMore = true, next = 2L)),
            reset = true,
            requestId = begun1.requestId,
        )
        val begun2 = p1.begin(reset = false)!!
        val p2 = begun2.applyResult(
            Result.success(page(listOf(item("PIN", pinned = true), item("C")), hasMore = false, next = 1L)),
            reset = false,
            requestId = begun2.requestId,
        )

        assertEquals(listOf("PIN", "B", "C"), p2.items.map { it.publicId })
        assertEquals(3, p2.items.map { it.publicId }.toSet().size)
    }

    // 7. 快速连点：同一时刻只允许一个请求在飞，重复 begin 直接返回 null。
    @Test
    fun `double tap only starts one request`() {
        val state = PublicFeedState()
        val first = state.begin(reset = true)!!
        assertNull("刷新未完成时再点刷新必须无效", first.begin(reset = true))

        val more = first.begin(reset = false)
        assertNull("加载更多进行中再次点击必须无效", more)
    }

    // 8a. 刷新失败：保留已有条目，刷新失败态可再次重试。
    @Test
    fun `refresh failure keeps existing items and offers retry`() {
        val seeded = PublicFeedState(items = listOf(item("A"), item("B")), cursor = 10L, hasMore = true)
        val begun = seeded.begin(reset = true)!!
        val failed = begun.applyResult(Result.failure(RuntimeException("network")), reset = true, requestId = begun.requestId)

        assertEquals(listOf("A", "B"), failed.items.map { it.publicId })
        assertTrue(failed.refreshFailed)
        assertFalse(failed.refreshing)
        assertTrue("刷新失败不应丢掉已有分页状态", failed.hasMore)
        assertNotNull(failed.begin(reset = true))
    }

    // 8b. 加载更多失败：保留条目与游标，可原地重试。
    @Test
    fun `load more failure keeps items and cursor and can retry`() {
        val seeded = PublicFeedState(items = listOf(item("A")), cursor = 10L, hasMore = true)
        val begun = seeded.begin(reset = false)!!
        val failed = begun.applyResult(Result.failure(RuntimeException("network")), reset = false, requestId = begun.requestId)

        assertEquals(listOf("A"), failed.items.map { it.publicId })
        assertTrue(failed.loadMoreFailed)
        assertEquals(10L, failed.cursor)
        assertNotNull("失败后必须还能重试", failed.begin(reset = false))
    }

    // 9. 搜索词切换：在飞的旧查询响应回来时 requestId 已失效，不得写回新列表。
    @Test
    fun `stale response from an abandoned query is ignored`() {
        val state = PublicFeedState(query = "备份")
        val begun = state.begin(reset = true)!!
        // 搜索词切换，旧请求被作废。
        val switched = state.forQuery("导出")
        val stale = switched.applyResult(
            Result.success(page(listOf(item("OLD")))),
            reset = true,
            requestId = begun.requestId,
        )

        assertTrue(stale.items.isEmpty())
        assertFalse(stale.hasMore)
        assertNull(stale.cursor)
    }

    // 10. 三个信息流切片互不污染：公开流成功/失败都不改写「我的」与「公告」。
    @Test
    fun `public result and failure do not pollute mine or announcements slices`() {
        val announcements = listOf(Announcement(id = 1, title = "公告条目"))
        var center = FeedbackCenterState(announcements = announcements)
        center = center.replaceMine(listOf(FeedbackItem(publicId = "M1", excerpt = "我的反馈")))

        val begun = center.public.begin(reset = true)!!
        center = center.copy(
            public = center.public.applyResult(Result.success(page(listOf(item("P1")))), true, begun.requestId),
        )
        assertEquals(1, center.mine.size)
        assertEquals(announcements, center.announcements)

        val begun2 = center.public.begin(reset = true)!!
        center = center.copy(
            public = center.public.applyResult(Result.failure(RuntimeException("net")), true, begun2.requestId),
        )
        assertEquals(1, center.mine.size)
        assertEquals(announcements, center.announcements)
    }

    // 11. Key 必须用稳定编号：去重辅助函数按 publicId 工作，空编号脏数据被丢弃，绝不靠下标兜底。
    @Test
    fun `stable id key dedupes and drops blank ids without index fallback`() {
        val merged = dedupeByPublicId(
            listOf(
                item("A"),
                item("A"),
                item(""),
                PublicFeedbackItem(publicId = "  ", excerpt = "空白编号"),
                item("B"),
            ),
        )
        assertEquals(listOf("A", "B"), merged.map { it.publicId })
    }

    // 12. 刷新成功是替换而不是追加。
    @Test
    fun `refresh success replaces the list instead of appending`() {
        val seeded = PublicFeedState(items = listOf(item("OLD1"), item("OLD2")), cursor = 30L, hasMore = true)
        val begun = seeded.begin(reset = true)!!
        val after = begun.applyResult(
            Result.success(page(listOf(item("NEW")))),
            reset = true,
            requestId = begun.requestId,
        )
        assertEquals(listOf("NEW"), after.items.map { it.publicId })
    }

    // 游标不前进时必须结束分页，避免无限加载。
    @Test
    fun `cursor that does not advance stops paging instead of looping`() {
        val seeded = PublicFeedState(items = listOf(item("A")), cursor = 10L, hasMore = true)
        val begun = seeded.begin(reset = false)!!
        val after = begun.applyResult(
            Result.success(page(listOf(item("B")), hasMore = true, next = 10L)),
            reset = false,
            requestId = begun.requestId,
        )
        assertFalse("游标未前进时必须结束", after.hasMore)
    }
}
