package me.rerere.rikkahub.ui.pages.feedback

import me.rerere.rikkahub.data.feedback.PublicFeedResponse
import me.rerere.rikkahub.data.feedback.PublicFeedbackItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 分页状态机回归：2.1.0 上「全部 → 加载更多」闪退的两条真实路径都在这里锁死。
 *
 * 1) 只有一条反馈时点加载更多：空页把游标清零，再点又拉回第一页，
 *    同一个 publicId 被追加两次，LazyColumn 的 key 重复直接抛 IllegalArgumentException。
 * 2) 有置顶反馈时：服务端 `ORDER BY pinned DESC, id DESC` 配 `id < before`，
 *    置顶条目每页都出现，同样触发重复 key。
 */
class FeedbackFeedPagingTest {

    private fun item(id: String, pinned: Boolean = false, cursor: Long? = id.hashCode().toLong()) =
        PublicFeedbackItem(publicId = id, pinned = pinned, cursor = cursor)

    private fun page(items: List<PublicFeedbackItem>, hasMore: Boolean? = null, next: Long? = null) =
        PublicFeedResponse(items = items, hasMore = hasMore, nextCursor = next)

    private fun stateWith(vararg items: PublicFeedbackItem): PublicFeedState {
        val first = PublicFeedState()
        val begun = first.begin(reset = true)!!
        return begun.applyResult(
            Result.success(page(items.toList(), hasMore = true, next = items.last().cursor)),
            reset = true,
            requestId = begun.requestId,
        )
    }

    @Test
    fun `single item then empty page hides load more and never re-fetches page one`() {
        val state = stateWith(item("A", cursor = 10))
        assertTrue(state.hasMore)
        assertEquals(10L, state.cursor)

        val more = state.begin(reset = false)!!
        val afterEmpty = more.applyResult(
            Result.success(page(emptyList(), hasMore = false, next = null)),
            reset = false,
            requestId = more.requestId,
        )

        assertFalse("空页必须结束分页", afterEmpty.hasMore)
        assertNull(afterEmpty.begin(reset = false))
        assertEquals(listOf("A"), afterEmpty.items.map { it.publicId })
    }

    @Test
    fun `pinned item repeated by an old server is deduplicated instead of crashing the list`() {
        val state = stateWith(item("PIN", pinned = true, cursor = 100), item("B", cursor = 99))
        val more = state.begin(reset = false)!!
        // 旧服务端第二页会把置顶的 PIN 再返回一次
        val after = more.applyResult(
            Result.success(page(listOf(item("PIN", pinned = true, cursor = 100), item("C", cursor = 98)))),
            reset = false,
            requestId = more.requestId,
        )

        assertEquals(listOf("PIN", "B", "C"), after.items.map { it.publicId })
        assertEquals(3, after.items.map { it.publicId }.toSet().size)
    }

    @Test
    fun `server has_more false on a full page stops paging`() {
        val state = stateWith(item("A", cursor = 10))
        val more = state.begin(reset = false)!!
        val after = more.applyResult(
            Result.success(
                page(
                    List(PUBLIC_FEED_PAGE_SIZE) { item("X$it", cursor = (100 - it).toLong()) },
                    hasMore = false,
                ),
            ),
            reset = false,
            requestId = more.requestId,
        )
        assertFalse(after.hasMore)
        assertNull(after.begin(reset = false))
    }

    @Test
    fun `missing has_more falls back to page size and treats an empty page as the end`() {
        val state = PublicFeedState()
        val first = state.begin(reset = true)!!
        val full = first.applyResult(
            Result.success(page(List(PUBLIC_FEED_PAGE_SIZE) { item("I$it", cursor = (200 - it).toLong()) })),
            reset = true,
            requestId = first.requestId,
        )
        assertTrue("旧服务端满页时保守认为还有下一页", full.hasMore)

        val more = full.begin(reset = false)!!
        val empty = more.applyResult(
            Result.success(page(emptyList(), hasMore = null, next = null)),
            reset = false,
            requestId = more.requestId,
        )
        assertFalse(empty.hasMore)
    }

    @Test
    fun `blank public ids and malformed entries never reach the list`() {
        val state = PublicFeedState()
        val first = state.begin(reset = true)!!
        val after = first.applyResult(
            Result.success(page(listOf(item(""), item("OK", cursor = 5), item("OK", cursor = 5)))),
            reset = true,
            requestId = first.requestId,
        )
        assertEquals(listOf("OK"), after.items.map { it.publicId })
    }

    @Test
    fun `double tap only starts one request`() {
        val state = PublicFeedState()
        val first = state.begin(reset = true)!!
        assertNull("首次刷新未完成时再点刷新必须无效", first.begin(reset = true))

        val loaded = first.applyResult(
            Result.success(page(listOf(item("A", cursor = 10)), hasMore = true, next = 10)),
            reset = true,
            requestId = first.requestId,
        )
        val more = loaded.begin(reset = false)!!
        assertNull("加载更多进行中再次点击必须无效", more.begin(reset = false))
    }

    @Test
    fun `stale response from an abandoned query is ignored`() {
        val state = PublicFeedState()
        val first = state.begin(reset = true)!!
        val switched = first.forQuery("导出")

        val stale = switched.applyResult(
            Result.success(page(listOf(item("OLD", cursor = 1)), hasMore = true, next = 1)),
            reset = true,
            requestId = first.requestId,
        )

        assertTrue(stale.items.isEmpty())
        assertFalse(stale.hasMore)
    }

    @Test
    fun `changing the query clears cursor and list but keeps mine tab untouched`() {
        val state = stateWith(item("A", cursor = 10))
        val next = state.forQuery("备份")

        assertEquals("备份", next.query)
        assertTrue(next.items.isEmpty())
        assertNull(next.cursor)
        assertFalse(next.hasMore)
        assertEquals(state.requestId + 1, next.requestId)
    }

    @Test
    fun `refresh failure keeps existing items and offers retry`() {
        val state = stateWith(item("A", cursor = 10), item("B", cursor = 9))
        val refresh = state.begin(reset = true)!!
        val failed = refresh.applyResult(
            Result.failure(IllegalStateException("offline")),
            reset = true,
            requestId = refresh.requestId,
        )

        assertEquals(listOf("A", "B"), failed.items.map { it.publicId })
        assertTrue(failed.refreshFailed)
        assertFalse(failed.refreshing)
        assertTrue("刷新失败不应丢掉已有分页状态", failed.hasMore)
        assertNotNull(failed.begin(reset = true))
    }

    @Test
    fun `load more failure keeps items and can be retried without losing cursor`() {
        val state = stateWith(item("A", cursor = 10))
        val more = state.begin(reset = false)!!
        val failed = more.applyResult(
            Result.failure(RuntimeException("timeout")),
            reset = false,
            requestId = more.requestId,
        )

        assertEquals(listOf("A"), failed.items.map { it.publicId })
        assertTrue(failed.loadMoreFailed)
        assertEquals(10L, failed.cursor)
        assertNotNull("失败后必须还能重试", failed.begin(reset = false))
    }

    @Test
    fun `cursor that does not advance stops paging instead of looping`() {
        val state = stateWith(item("A", cursor = 10))
        val more = state.begin(reset = false)!!
        val after = more.applyResult(
            Result.success(page(listOf(item("B", cursor = 10)), hasMore = true, next = 10)),
            reset = false,
            requestId = more.requestId,
        )
        assertFalse("游标未前进时必须结束，否则会无限加载", after.hasMore)
    }

    @Test
    fun `refresh success replaces the list instead of appending`() {
        val state = stateWith(item("A", cursor = 10), item("B", cursor = 9))
        val refresh = state.begin(reset = true)!!
        val after = refresh.applyResult(
            Result.success(page(listOf(item("C", cursor = 30)), hasMore = false, next = 30)),
            reset = true,
            requestId = refresh.requestId,
        )
        assertEquals(listOf("C"), after.items.map { it.publicId })
        assertEquals(30L, after.cursor)
    }

    /**
     * 用户实机症状：只有一条反馈，返回里也没有 has_more，页面上却仍然有「加载更多」。
     * 不满页必须直接判定为末页（`has_more ?: size >= PAGE_SIZE` 的优先级一旦写错，
     * 这里就会变成「永远还有下一页」，甚至整段代码编译不过）。
     */
    @Test
    fun `short first page from an old server hides load more`() {
        val state = PublicFeedState()
        val first = state.begin(reset = true)!!
        val after = first.applyResult(
            Result.success(page(listOf(item("ONLY", cursor = 7)))),
            reset = true,
            requestId = first.requestId,
        )

        assertFalse("单条反馈不允许再显示加载更多", after.hasMore)
        assertFalse(after.canLoadMore)
        assertNull(after.begin(reset = false))
        assertEquals(listOf("ONLY"), after.items.map { it.publicId })
    }

    /** 多页 + 置顶重复的完整翻页：任何时刻 `items` 的 publicId 都必须唯一，否则 LazyColumn 直接崩。 */
    @Test
    fun `paging through repeated pinned rows keeps every key unique`() {
        var state = PublicFeedState()
        state = state.begin(reset = true)!!.let { begun ->
            begun.applyResult(
                Result.success(
                    page(
                        listOf(item("PIN", pinned = true, cursor = 90), item("A", cursor = 89)),
                        hasMore = true,
                        next = 89,
                    ),
                ),
                reset = true,
                requestId = begun.requestId,
            )
        }
        // 旧服务端每一页都把置顶行再吐一次，第二页还混进一条已经见过的 A
        listOf(
            listOf(item("PIN", pinned = true, cursor = 90), item("A", cursor = 89), item("B", cursor = 88)),
            listOf(item("PIN", pinned = true, cursor = 90), item("B", cursor = 88), item("C", cursor = 87)),
        ).forEach { incoming ->
            val begun = state.begin(reset = false)!!
            state = begun.applyResult(
                Result.success(page(incoming, hasMore = true, next = incoming.last().cursor)),
                reset = false,
                requestId = begun.requestId,
            )
            val ids = state.items.map { it.publicId }
            assertEquals("第 ${ids.size} 条时 key 必须唯一", ids.size, ids.toSet().size)
        }

        assertEquals(listOf("PIN", "A", "B", "C"), state.items.map { it.publicId })
    }
}
