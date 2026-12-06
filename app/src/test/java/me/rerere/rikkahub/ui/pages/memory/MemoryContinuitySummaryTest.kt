package me.rerere.rikkahub.ui.pages.memory

import me.rerere.rikkahub.data.db.entity.MemoryRecallRecord
import me.rerere.rikkahub.data.model.MemoryFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.2.4 记忆中心「连续性」卡片的纯函数：统计、近期会话筛选、召回摘要。
 *
 * 这些断言用合成数据，不碰真实记忆和聊天；卡片文案只是它们的展示层，
 * 数字和筛选规则不对时先改这里的行为，而不是在 Compose 页面里凑。
 */
class MemoryContinuitySummaryTest {

    private fun memory(path: String, content: String = "---\ntitle: t\n---\nbody") =
        MemoryFile(path = path, content = content, updatedAt = 0L)

    private fun area(path: String, title: String) =
        memory(path, "---\ntitle: $title\ndescription: d\n---\nbody")

    @Test
    fun `core counts only preferences profile and ongoing items`() {
        val counts = continuityCounts(
            listOf(
                memory(MemoryFile.PREFERENCES_PATH),
                memory(MemoryFile.PROFILE_PATH),
                memory("/nickname.md"),
                area("/areas/reading.md", "读书计划"),
                area("/areas/health.md", "健身"),
                memory("/people/zhang.md"),
                memory("/topics/kotlin.md", "---\ntitle: kotlin\n---\nbody"),
            ),
        )

        assertEquals(2, counts.profile)
        assertEquals(1, counts.preferences)
        assertEquals(2, counts.ongoing)
        assertEquals(5, counts.total)
        assertTrue(counts.hasAny)
    }

    @Test
    fun `empty memory library has nothing to carry over`() {
        val counts = continuityCounts(emptyList())

        assertEquals(ContinuityCounts(), counts)
        assertFalse(counts.hasAny)
        assertEquals(0, counts.total)
    }

    @Test
    fun `deleted files never count toward continuity`() {
        val counts = continuityCounts(
            listOf(
                memory(MemoryFile.PREFERENCES_PATH).copy(deletedAt = 1_700_000_000_000L),
                memory("/nickname.md"),
            ),
        )

        assertEquals(1, counts.profile)
        assertEquals(0, counts.preferences)
    }

    @Test
    fun `recent sessions keep the latest three titled chats`() {
        val sessions = listOf(
            RecentSession("a", "旧对话", 10L),
            RecentSession("b", "最新对话", 40L),
            RecentSession("c", "", 50L),
            RecentSession("d", "第三新", 30L),
            RecentSession("e", "第二新", 35L),
        )

        val picked = recentSessions(sessions)

        assertEquals(3, picked.size)
        assertEquals(listOf("b", "e", "d"), picked.map { it.conversationId })
    }

    @Test
    fun `recent sessions return empty for blank titles only`() {
        val picked = recentSessions(
            listOf(RecentSession("a", "  ", 1L), RecentSession("b", "", 2L)),
        )

        assertTrue(picked.isEmpty())
    }

    @Test
    fun `recent sessions of no data stay empty instead of padded`() {
        assertTrue(recentSessions(emptyList()).isEmpty())
    }

    @Test
    fun `recall summary counts arrays in the stored record`() {
        val record = MemoryRecallRecord(
            id = "1",
            scope = "assistant",
            conversationId = "c",
            recordedAt = 1_700_000_000_000L,
            matches = """["/a.md","/b.md","/c.md"]""",
            injected = """["/a.md","/b.md"]""",
            toolReads = "[]",
            tokens = 420,
            elapsedMillis = 12,
        )

        val summary = recallSummary(record)!!

        assertEquals(1_700_000_000_000L, summary.recordedAt)
        assertEquals(3, summary.matched)
        assertEquals(2, summary.injected)
        assertEquals(420, summary.tokens)
    }

    @Test
    fun `broken recall payload degrades to zero instead of crashing`() {
        val record = MemoryRecallRecord(
            id = "2",
            scope = "assistant",
            conversationId = "c",
            recordedAt = 1L,
            matches = "not-json",
            injected = "",
            toolReads = "[]",
            tokens = 0,
            elapsedMillis = 0,
        )

        val summary = recallSummary(record)!!

        assertEquals(0, summary.matched)
        assertEquals(0, summary.injected)
    }

    @Test
    fun `no recall record means no recall row`() {
        assertNull(recallSummary(null))
    }
}
