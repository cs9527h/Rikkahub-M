package me.rerere.rikkahub.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * RM-006 / RM-064：完成通知去重状态必须有硬上限，且去重窗口语义不能被边界改动破坏。
 *
 * 纯 JVM 用例，不依赖 Android 框架；时钟由测试控制，便于推进时间验证窗口与淘汰。
 */
class DoneNotificationDedupeTest {

    private fun newDedupe(windowMillis: Long = 5_000L, maxEntries: Int = 256) =
        DoneNotificationDedupe(windowMillis, maxEntries, clock = { now })

    private var now = 0L

    @Test
    fun `same preview within the dedupe window is suppressed`() {
        val dedupe = newDedupe()
        val id = Uuid.random()

        dedupe.record(id, "preview-a")

        assertTrue(dedupe.shouldSuppress(id, "preview-a"))
    }

    @Test
    fun `after the window elapses the same preview is allowed again`() {
        val dedupe = newDedupe()
        val id = Uuid.random()

        dedupe.record(id, "preview-a")
        now = 5_001L

        assertFalse(dedupe.shouldSuppress(id, "preview-a"))
    }

    @Test
    fun `a different preview bypasses suppression even inside the window`() {
        val dedupe = newDedupe()
        val id = Uuid.random()

        dedupe.record(id, "preview-a")

        assertFalse(dedupe.shouldSuppress(id, "preview-b"))
    }

    @Test
    fun `entries never exceed the fixed upper bound after many conversations`() {
        val dedupe = newDedupe(maxEntries = 8)

        repeat(1_000) { index ->
            dedupe.record(Uuid.random(), "preview-$index")
        }

        assertTrue("size=${dedupe.size()} exceeds cap", dedupe.size() <= 8)
        assertEquals(8, dedupe.size())
    }

    @Test
    fun `eviction drops the least recently used entry`() {
        val dedupe = newDedupe(maxEntries = 2)
        val first = Uuid.random()
        val second = Uuid.random()
        val third = Uuid.random()

        dedupe.record(first, "p1")
        dedupe.record(second, "p2")
        // 重新访问 first，让 second 成为最久未用。
        assertFalse(dedupe.shouldSuppress(first, "other"))
        dedupe.record(third, "p3")

        assertFalse(dedupe.shouldSuppress(second, "p2"))
        assertTrue(dedupe.shouldSuppress(first, "p1"))
        assertTrue(dedupe.shouldSuppress(third, "p3"))
    }
}
