package me.rerere.rikkahub.data.dailyquote

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/**
 * 管线级模拟：9 种语言 × 6 个题材，喂「不合格模型」的原始输出，验证最终落盘的那一句
 * 一定符合长度契约、并且第二轮重复输出会被挡住。
 *
 * 真实模型调用需要 API Key，单测不能联网，所以这里用固定语料模拟「模型不听劝、
 * 照样吐长句」的情况：这正是长度契约兜底要覆盖的失败模式。
 */
class DailyQuotePipelineTest {
    private val languageSamples = mapOf(
        "zh" to "生活不是等待风暴过去，而是学会在雨中跳舞，然后慢慢撑开伞把湿漉漉的鞋子晾在门口。",
        "zh-rTW" to "生活不是等待風暴過去，而是學會在雨中跳舞，然後慢慢撐開傘把濕漉漉的鞋子晾在門口。",
        "ja" to "雨の日は傘をさして歩くだけでも、少しだけ心が軽くなるものです。だから今日はゆっくり行きましょう。",
        "ko" to "비 오는 날 우산을 쓰고 걷는 것만으로도 마음이 조금 가벼워집니다. 그래서 오늘은 조금 천천히 걸어요.",
        "th" to "วันฝนตกแค่กางร่มเดินเล่นก็ทำให้ใจเบาลงได้บ้าง วันนี้ลองเดินช้า ๆ ดูนะ แล้วจะรู้สึกได้ถึงอากาศเย็น ๆ",
        "ru" to "Запах дождя на сухой земле называется петрикор, и появляется он из масел, которые растения выделяют в засуху.",
        "de" to "Der Geruch von Regen auf trockener Erde heißt Petrichor und entsteht aus Ölen, die Pflanzen in Trockenheit abgeben.",
        "ar" to "رائحة المطر على التراب الجاف تسمى بتريكور، وتأتي من زيوت تفرزها النباتات في فترات الجفاف الطويلة.",
        "en" to "The smell of rain on dry earth is called petrichor, and it comes from plant oils released during dry spells into the soil.",
    )

    private fun pipeline(language: String, theme: DailyQuoteTheme, history: List<String>): DailyQuoteGeneration.Result =
        runBlocking {
            DailyQuoteGeneration.generateAcceptedQuote(history) { _, _ ->
                // 模拟模型输出：原始长句 → 经过与生产一致的清洗契约
                DailyQuotePrompt.sanitize(languageSamples.getValue(language), language)
            }
        }.also { result ->
            // 每次调用都必须带上题材角度；这里只断言方向函数本身覆盖了 6 个题材
            val direction = DailyQuotePrompt.direction(
                date = LocalDate.of(2026, 12, 7),
                theme = theme,
                language = language,
            )
            assertTrue("题材 ${theme.key} 的角度没有进提示词", direction.contains(theme.angle))
        }

    @Test
    fun `every language and theme ends up inside the two line contract`() {
        languageSamples.keys.forEach { language ->
            DailyQuoteTheme.entries.forEach { theme ->
                val result = pipeline(language, theme, emptyList())

                val text = requireNotNull(result.text) { "$language / ${theme.key} 没有产出" }
                assertTrue(
                    "$language / ${theme.key} 超过两行：$text",
                    DailyQuoteLength.fitsTwoLines(text),
                )
                assertTrue(
                    "$language / ${theme.key} 超过字数上限：$text",
                    DailyQuoteLength.contentCharCount(text) <= DailyQuoteLength.maxCharsFor(language),
                )
                assertEquals("$language / ${theme.key} 不该重试", 1, result.attempts)
            }
        }
    }

    @Test
    fun `the same model output twice is rejected on the second slot`() {
        languageSamples.keys.forEach { language ->
            val first = pipeline(language, DailyQuoteTheme.LIFE, emptyList())
            val firstText = requireNotNull(first.text)

            val second = pipeline(language, DailyQuoteTheme.LIFE, listOf(firstText))
            assertEquals("$language 重复输出没有被挡下", 2, second.attempts)
            assertTrue("$language 上一次的句子进了拒绝列表", second.rejected.contains(firstText))
        }
    }

    @Test
    fun `history stays bounded while rotating themes`() {
        var history = emptyList<String>()
        // 模拟 60 个时段：每天两句，题材按轮换走
        repeat(60) { index ->
            val language = "zh"
            val theme = DailyQuoteTheme.entries[index % DailyQuoteTheme.entries.size]
            val direction = DailyQuotePrompt.direction(
                date = LocalDate.of(2026, 12, 7).plusDays(index.toLong() / 2),
                theme = theme,
                language = language,
            )
            assertTrue(direction.contains(theme.angle))

            // 每个时段输出同一句 → 第二次起全部判重，历史长度因此不会膨胀
            val result = pipeline(language, theme, history)
            if (result.text != null) {
                history = DailyQuoteDedup.record(history, result.text)
            }
            assertTrue("历史超过 30 条", history.size <= DailyQuoteDedup.HISTORY_LIMIT)
        }
        assertEquals(1, history.size)
    }

    @Test
    fun `search is skipped for themes that do not need facts`() {
        // 需求「不强制所有题材联网」：生活/哲学/温暖三类连搜索关键词都不该有
        listOf(DailyQuoteTheme.LIFE, DailyQuoteTheme.PHILOSOPHY, DailyQuoteTheme.WARMTH).forEach { theme ->
            assertTrue("${theme.key} 不应该需要联网", !DailyQuotePrompt.needsSearch(theme))
            assertEquals("", DailyQuotePrompt.searchQuery(LocalDate.of(2026, 12, 7), theme, Locale.US))
        }
        listOf(DailyQuoteTheme.POETRY, DailyQuoteTheme.KNOWLEDGE, DailyQuoteTheme.SEASONAL).forEach { theme ->
            assertTrue("${theme.key} 应该允许联网取材", DailyQuotePrompt.needsSearch(theme))
            assertTrue(DailyQuotePrompt.searchQuery(LocalDate.of(2026, 12, 7), theme, Locale.US).isNotBlank())
        }
    }
}
