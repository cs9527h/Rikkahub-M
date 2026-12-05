package me.rerere.rikkahub.data.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 反馈中心「加载更多」闪退的回归测试。
 *
 * 线上堆栈是 `IllegalArgumentException: Key ... was already used`（Compose Lazy 列表），
 * 根因是服务端置顶项按 `pinned DESC, id DESC` 排序但游标只带 id，翻页会重复返回
 * 同一条；旧代码直接 `old + new`，重复 public_id 进入 `LazyColumn(key = publicId)`。
 */
class FeedbackFeedPagingTest {

    private fun item(id: String, cursor: Long?, pinned: Boolean = false) = PublicFeedbackItem(
        publicId = id,
        cursor = cursor,
        pinned = pinned,
        excerpt = "excerpt-$id",
    )

    /** 还原服务端真实返回：置顶项永远第一，后面才是 id 倒序的普通条目。 */
    private fun page(pinnedId: Long?, ids: Iterable<Long>): List<PublicFeedbackItem> = buildList {
        if (pinnedId != null) add(item("fb-$pinnedId", pinnedId, pinned = true))
        ids.forEach { add(item("fb-$it", it)) }
    }

    @Test
    fun `duplicate pinned row across pages is collapsed and never produces duplicate keys`() {
        val first = FeedbackFeedPaging.reset(page(5, 100L downTo 82L))
        assertEquals(20, first.items.size)
        assertEquals("游标取最后一条普通条目，而不是置顶项", 82L, first.cursor)
        assertTrue("满页应允许继续加载", first.hasMore)

        // 第二页：置顶 fb-5 又被带回来 + 19 条新数据
        val merged = FeedbackFeedPaging.merge(
            existing = first.items,
            incoming = page(5, 81L downTo 63L),
            requestedBefore = first.cursor,
        )

        val keys = merged.items.map { it.publicId }
        assertEquals("列表里的 key 必须唯一，否则 LazyColumn 直接崩", keys.size, keys.distinct().size)
        assertEquals(39, merged.items.size)
        assertEquals("只应新增 19 条，置顶的那条不能再算一次", 19, merged.added)
        assertEquals(63L, merged.cursor)
        assertTrue(merged.hasMore)
    }

    @Test
    fun `duplicate inside one page is collapsed`() {
        val merged = FeedbackFeedPaging.reset(
            listOf(item("fb-1", 30), item("fb-1", 30), item("fb-2", 29)),
        )
        assertEquals(listOf("fb-1", "fb-2"), merged.items.map { it.publicId })
        assertEquals(2, merged.added)
    }

    @Test
    fun `blank public id is dropped instead of becoming a shared key`() {
        val merged = FeedbackFeedPaging.reset(listOf(item("", 9), item("fb-1", 8)))
        assertEquals(listOf("fb-1"), merged.items.map { it.publicId })
    }

    @Test
    fun `empty page is the end and keeps the last cursor`() {
        val first = FeedbackFeedPaging.reset(page(null, 29L downTo 10L))
        val merged = FeedbackFeedPaging.merge(first.items, emptyList(), requestedBefore = first.cursor)
        assertFalse(merged.hasMore)
        assertEquals(10L, merged.cursor)
        assertEquals(first.items, merged.items)
    }

    @Test
    fun `short page is the end even when cursor advanced`() {
        val first = FeedbackFeedPaging.reset(page(null, 29L downTo 10L))
        val merged = FeedbackFeedPaging.merge(first.items, listOf(item("fb-9", 9)), requestedBefore = first.cursor)
        assertFalse(merged.hasMore)
        assertEquals(21, merged.items.size)
    }

    @Test
    fun `page made only of duplicates stops instead of refetching forever`() {
        val first = FeedbackFeedPaging.reset(page(null, 29L downTo 10L))
        val merged = FeedbackFeedPaging.merge(
            existing = first.items,
            incoming = page(null, 29L downTo 10L),
            requestedBefore = first.cursor,
        )
        assertFalse(merged.hasMore)
        assertEquals(0, merged.added)
    }

    @Test
    fun `a page with only pinned rows stops instead of skipping the regular segment`() {
        val merged = FeedbackFeedPaging.merge(
            existing = emptyList(),
            incoming = (1L..20L).map { item("pin-$it", it, pinned = true) },
            requestedBefore = null,
        )
        assertFalse("全是置顶时无法安全推导下一页边界", merged.hasMore)
    }

    @Test
    fun `reset drops previously loaded rows`() {
        val previous = listOf(item("old", 99))
        val page = FeedbackFeedPaging.reset(listOf(item("new", 50)))
        assertTrue(previous.isNotEmpty())
        assertEquals(listOf("new"), page.items.map { it.publicId })
    }

    @Test
    fun `append request is dropped while another append is in flight`() {
        val gate = FeedRequestGate()
        val first = gate.begin(reset = false)!!
        assertNull(gate.begin(reset = false))
        gate.finish(first)
        assertTrue(gate.begin(reset = false) != null)
    }

    @Test
    fun `reset supersedes in-flight append and stale response is ignored`() {
        val gate = FeedRequestGate()
        val append = gate.begin(reset = false)!!
        val reset = gate.begin(reset = true)!!

        assertFalse("换搜索词后旧响应必须丢弃", gate.isCurrent(append))
        assertTrue(gate.isCurrent(reset))

        gate.finish(append)
        gate.finish(reset)
        assertTrue("两个请求都结束后可以重新追加", gate.begin(reset = false) != null)
    }

    @Test
    fun `append waits until reset settles`() {
        val gate = FeedRequestGate()
        val reset = gate.begin(reset = true)!!
        assertNull("重置未结束时不能追加", gate.begin(reset = false))
        gate.finish(reset)
        assertTrue(gate.begin(reset = false) != null)
    }
}
