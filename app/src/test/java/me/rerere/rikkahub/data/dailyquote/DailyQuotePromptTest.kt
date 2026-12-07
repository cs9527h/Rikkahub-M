package me.rerere.rikkahub.data.dailyquote

import me.rerere.search.SearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class DailyQuotePromptTest {
    private val date = LocalDate.of(2026, 12, 6)

    @Test
    fun `theme changes between noon and midnight and across days`() {
        val morning = DailyQuotePrompt.themeFor(date, "2026-12-06-AM")
        val midnight = DailyQuotePrompt.themeFor(date, "2026-12-06-PM")
        val nextMorning = DailyQuotePrompt.themeFor(date.plusDays(1), "2026-12-07-AM")

        assertNotEquals(morning, midnight)
        assertNotEquals(morning, nextMorning)
        assertEquals(DailyQuoteTheme.entries.size, DailyQuoteTheme.entries.toSet().size)
    }

    @Test
    fun `six themes cover the product categories and none is a news angle`() {
        assertEquals(
            listOf("life", "poetry", "knowledge", "philosophy", "warmth", "seasonal"),
            DailyQuoteTheme.entries.map { it.key },
        )
        // 「今日科学史」「文化发现」这类必然写成新闻摘要的角度已经删除
        DailyQuoteTheme.entries.forEach {
            assertFalse(it.angle.contains("this day in"))
            assertFalse(it.angle.contains("discovery"))
        }
    }

    @Test
    fun `online lookup is limited to themes that need facts or freshness`() {
        assertEquals(
            setOf(DailyQuoteTheme.POETRY, DailyQuoteTheme.KNOWLEDGE, DailyQuoteTheme.SEASONAL),
            DailyQuoteTheme.entries.filter { DailyQuotePrompt.needsSearch(it) }.toSet(),
        )
        // 生活感悟、哲学思考、温暖鼓励不发搜索请求：既满足「不强制联网」，也不平白多一次 API 调用
        listOf(DailyQuoteTheme.LIFE, DailyQuoteTheme.PHILOSOPHY, DailyQuoteTheme.WARMTH).forEach {
            assertEquals("", DailyQuotePrompt.searchQuery(date, it, Locale.SIMPLIFIED_CHINESE))
            assertEquals("", DailyQuotePrompt.searchQuery(date, it, Locale.US))
        }
    }

    @Test
    fun `search query uses local date and selected theme`() {
        val query = DailyQuotePrompt.searchQuery(
            date,
            DailyQuoteTheme.SEASONAL,
            Locale.SIMPLIFIED_CHINESE,
        )
        assertTrue(query.contains("12月6日"))
        assertTrue(query.contains("节气"))

        val english = DailyQuotePrompt.searchQuery(
            date,
            DailyQuoteTheme.POETRY,
            Locale.US,
        )
        assertTrue(english.contains("December 6"))
        assertTrue(english.contains("poem"))
    }

    @Test
    fun `search context keeps short titles and truncates long snippets`() {
        val items = (1..6).map { index ->
            SearchResult.SearchResultItem(
                title = "title $index",
                url = "https://example.com/$index",
                text = "word ".repeat(200),
                publishedDate = "2026-12-06",
            )
        }

        val context = DailyQuotePrompt.formatSearchContext(items, maxItems = 4, maxCharsPerItem = 20, maxTotalChars = 200)

        assertTrue(context.startsWith("1. title 1 | published: 2026-12-06"))
        assertTrue(context.contains("4. title 4"))
        assertTrue(!context.contains("5. title 5"))
        assertTrue(context.length <= 200)
    }

    @Test
    fun `sanitize strips citations quotes markdown and keeps one line`() {
        val raw = """
            **“今日大雪：把日子过成一首慢诗。”** [citation,example.com](abc123)
            第二行不应该出现
        """.trimIndent()

        assertEquals("今日大雪：把日子过成一首慢诗。", DailyQuotePrompt.sanitize(raw, "zh"))
    }

    @Test
    fun `sanitize keeps a leading year but removes list markers`() {
        assertEquals("2026年12月6日，大雪。", DailyQuotePrompt.sanitize("1. 2026年12月6日，大雪。", "zh"))
        assertEquals("今日大雪，宜慢慢生活。", DailyQuotePrompt.sanitize("- 今日大雪，宜慢慢生活。", "zh"))
    }

    @Test
    fun `sanitize caps very long chinese output at the character budget`() {
        val result = DailyQuotePrompt.sanitize("字".repeat(120), "zh")
        // 中文契约是 12～24 字并且两行内；这里两者同时成立
        assertEquals("字".repeat(DailyQuoteLength.maxCharsFor("zh")), result)
        assertTrue(DailyQuoteLength.fitsTwoLines(result))
    }

    @Test
    fun `sanitize cuts at a sentence boundary instead of trailing off`() {
        val raw = "这是第一句完整的话，今天阳光很好。这是第二句很长的话，绝对不应该被截断到一半就结束，因为那样读起来不完整。"
        val result = DailyQuotePrompt.sanitize(raw, "zh")
        assertEquals("这是第一句完整的话，今天阳光很好。", result)
    }

    @Test
    fun `reported three line news style quote is collapsed into the two line budget`() {
        // 实机反馈原句：42 字、三行、新闻摘要式。长度契约必须把它收敛到两行内。
        val reported = "红海与印尼近海珊瑚礁里新发现的五种微型海马，最大的也不到二点五厘米。"
        val result = DailyQuotePrompt.sanitize(reported, "zh")

        assertTrue("结果仍然超过两行宽：$result", DailyQuoteLength.fitsTwoLines(result))
        assertTrue("中文字数仍然超过上限：$result", DailyQuoteLength.contentCharCount(result) <= 24)
        // 停在分句边界，不是切在半个词中间，也不留下孤零零的逗号
        assertEquals("红海与印尼近海珊瑚礁里新发现的五种微型海马", result)
        assertFalse(result.contains("厘米"))
    }

    @Test
    fun `direction asks for the short length up front and forbids news style`() {
        val direction = DailyQuotePrompt.direction(
            date = date,
            theme = DailyQuoteTheme.KNOWLEDGE,
            language = "zh",
            previousLines = listOf("相信自己，你可以的"),
            retryFor = "红海与印尼近海珊瑚礁里新发现的五种微型海马",
        )

        assertTrue(direction.contains("overrides any earlier tone or length requirement"))
        assertTrue(direction.contains("Chinese"))
        assertTrue(direction.contains("12-24"))
        assertTrue(direction.contains("Never write a long passage and then cut it"))
        assertTrue(direction.contains("news-style summaries"))
        assertTrue(direction.contains("相信自己，你可以的"))
        assertTrue(direction.contains("too close to something already shown"))
        assertTrue(direction.contains("Never mention the time of day"))
        assertTrue(direction.contains("cannot be confirmed"))
        // 旧版「三行以内」必须已经消失，否则模型会同时收到两套长度要求
        assertFalse(direction.contains("three short lines"))
        assertFalse(direction.contains("three lines"))
    }

    @Test
    fun `direction gives latin languages a width based cap`() {
        val direction = DailyQuotePrompt.direction(date, DailyQuoteTheme.LIFE, "en")
        assertTrue(direction.contains("English"))
        assertTrue(direction.contains("at most 56 characters"))
        assertFalse(direction.contains("12-24"))
    }

    @Test
    fun `direction omits history block when there is nothing shown yet`() {
        val direction = DailyQuotePrompt.direction(date, DailyQuoteTheme.WARMTH, "zh")
        assertFalse(direction.contains("already shown recently"))
        assertFalse(direction.contains("too close to something already shown"))
    }

    @Test
    fun `direction only mentions the newest few history lines`() {
        val history = (1..12).map { "第${it}句旧文案。" }
        val direction = DailyQuotePrompt.direction(date, DailyQuoteTheme.POETRY, "zh", previousLines = history)
        // 提示词只回灌最近 8 条，太长的历史既没用也浪费上下文
        assertTrue(direction.contains("第12句旧文案。"))
        assertTrue(direction.contains("第5句旧文案。"))
        assertFalse(direction.contains("第1句旧文案。"))
    }
}
