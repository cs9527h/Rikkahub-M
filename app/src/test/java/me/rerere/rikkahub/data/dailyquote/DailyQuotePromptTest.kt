package me.rerere.rikkahub.data.dailyquote

import me.rerere.search.SearchResult
import org.junit.Assert.assertEquals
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
            DailyQuoteTheme.HISTORY,
            Locale.US,
        )
        assertTrue(english.contains("December 6"))
        assertTrue(english.contains("science culture history"))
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

        assertEquals("今日大雪：把日子过成一首慢诗。", DailyQuotePrompt.sanitize(raw))
    }

    @Test
    fun `sanitize keeps a leading year but removes list markers`() {
        assertEquals("2026年12月6日，大雪。", DailyQuotePrompt.sanitize("1. 2026年12月6日，大雪。"))
        assertEquals("今日大雪，宜慢慢生活。", DailyQuotePrompt.sanitize("- 今日大雪，宜慢慢生活。"))
    }

    @Test
    fun `sanitize caps very long output`() {
        val result = DailyQuotePrompt.sanitize("字".repeat(120), maxChars = 48)
        assertEquals(48, result.length)
    }

    @Test
    fun `direction includes previous line and overrides old tone`() {
        val direction = DailyQuotePrompt.direction(
            date = date,
            theme = DailyQuoteTheme.SCIENCE,
            previousText = "相信自己，你可以的",
        )

        assertTrue(direction.contains("overrides any earlier tone or length requirement"))
        assertTrue(direction.contains("Do not reuse"))
        assertTrue(direction.contains("相信自己，你可以的"))
        assertTrue(direction.contains("science or nature fact"))
        assertTrue(direction.contains("Never mention the time of day"))
        assertTrue(direction.contains("three short lines"))
    }

    @Test
    fun `sanitize cuts at a sentence boundary instead of trailing off`() {
        val raw = "这是第一句完整的话，今天阳光很好。这是第二句很长的话，绝对不应该被截断到一半就结束，因为那样读起来不完整。"
        val result = DailyQuotePrompt.sanitize(raw, maxChars = 42)
        assertEquals("这是第一句完整的话，今天阳光很好。", result)
    }
}
