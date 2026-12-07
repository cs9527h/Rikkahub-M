package me.rerere.rikkahub.data.dailyquote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 最近 30 条去重的回归：完全重复、轻微改写、以及历史裁剪。
 */
class DailyQuoteDedupTest {
    private val life = "生活不是等待风暴过去，而是学会在雨中跳舞。"
    private val warmth = "累了就把手机放下，窗外的风比评论更值得听。"
    private val knowledge = "企鹅的膝盖藏在羽毛下面，所以看起来像不会弯腿。"

    @Test
    fun `exact repeat is detected even with different punctuation and spacing`() {
        assertTrue(DailyQuoteDedup.isDuplicate(life, listOf("生活不是等待风暴过去 而是学会在雨中跳舞")))
        assertTrue(DailyQuoteDedup.isDuplicate("BELIEVE IN YOURSELF", listOf("believe in yourself.")))
    }

    @Test
    fun `light rewording of the same sentence counts as duplicate`() {
        assertTrue(
            "换一两个词的同一句鸡汤必须挡住",
            DailyQuoteDedup.isDuplicate(
                "相信自己，你一定可以的。",
                listOf("相信自己，你可以的。"),
            ),
        )
    }

    @Test
    fun `added tail on the same line counts as duplicate`() {
        assertTrue(DailyQuoteDedup.isDuplicate("把今天过成一首诗吧", listOf("把今天过成一首诗")))
    }

    @Test
    fun `different sentences on different themes are not duplicates`() {
        val history = listOf(life, warmth, knowledge)
        listOf(
            "雪落下来的声音，比你想象的更轻。",
            "海马是唯一由雄性怀孕的动物。",
            "把今天过好，就是最长的远行。",
        ).forEach { candidate ->
            assertFalse("$candidate 不该被判重", DailyQuoteDedup.isDuplicate(candidate, history))
        }
    }

    @Test
    fun `similarity is symmetric and bounded`() {
        val a = "山里的雾散得慢"
        val b = "山上的雾散得比想象慢"
        assertEquals(DailyQuoteDedup.similarity(a, b), DailyQuoteDedup.similarity(b, a), 1e-9)
        assertEquals(1.0, DailyQuoteDedup.similarity(a, a), 1e-9)
        assertEquals(0.0, DailyQuoteDedup.similarity(a, "完全不同的一句话"), 1e-9)
        assertTrue(DailyQuoteDedup.similarity(a, b) < DailyQuoteDedup.SIMILARITY_THRESHOLD)
    }

    @Test
    fun `normalization keeps letters and digits only`() {
        assertEquals("abc123", DailyQuoteDedup.normalize("A B C， 1-2-3！"))
        assertEquals("生活不是等待风暴过去", DailyQuoteDedup.normalize("生活不是等待风暴过去。"))
    }

    @Test
    fun `record keeps only the newest thirty lines`() {
        var history = emptyList<String>()
        repeat(40) { index ->
            history = DailyQuoteDedup.record(history, "第${index}句完全不同的短句")
        }
        assertEquals(DailyQuoteDedup.HISTORY_LIMIT, history.size)
        assertEquals("第39句完全不同的短句", history.last())
        assertFalse(history.contains("第9句完全不同的短句"))
        assertTrue(history.contains("第10句完全不同的短句"))
    }

    @Test
    fun `record drops the exact same line before appending it again`() {
        val history = DailyQuoteDedup.record(emptyList(), life)
        val again = DailyQuoteDedup.record(history, "生活不是等待风暴过去 而是学会在雨中跳舞")
        assertEquals(1, again.size)
        assertEquals("生活不是等待风暴过去 而是学会在雨中跳舞", again.last())
    }

    @Test
    fun `record ignores blank output and keeps history intact`() {
        val history = listOf(life)
        assertSame(history, DailyQuoteDedup.record(history, "   "))
    }

    @Test
    fun `empty history never reports a duplicate`() {
        assertFalse(DailyQuoteDedup.isDuplicate("任何一句", emptyList()))
        assertFalse(DailyQuoteDedup.isDuplicate("", listOf(life)))
    }

    @Test
    fun `direction history length is shorter than the dedup window`() {
        // 判重看 30 条，提示词只回灌 8 条：口径不同但不能反着来
        assertTrue(DailyQuoteDedup.PROMPT_HISTORY < DailyQuoteDedup.HISTORY_LIMIT)
    }
}
