package me.rerere.rikkahub.data.dailyquote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * 「最多两行」长度契约的回归。
 *
 * 用产品实际发布的 9 种语言语料各跑一遍：无论模型吐出多长的一段，
 * 收敛后都必须满足「显示宽度 ≤ 56 单位」且「字数 ≤ 该语言上限」，
 * 并且停在整句/分句/词边界，不切半个字、不切坏代理对。
 */
class DailyQuoteLengthTest {
    private val longSamples = mapOf(
        "zh" to "生活不是等待风暴过去，而是学会在雨中跳舞，然后慢慢撑开伞，把湿漉漉的鞋子晾在门口。",
        "zh-rTW" to "生活不是等待風暴過去，而是學會在雨中跳舞，然後慢慢撐開傘，把濕漉漉的鞋子晾在門口。",
        "ja" to "雨の日は傘をさして歩くだけでも、少しだけ心が軽くなるものです。だから今日はゆっくり行きましょう。",
        "ko" to "비 오는 날 우산을 쓰고 걷는 것만으로도 마음이 조금 가벼워집니다. 그래서 오늘은 조금 천천히 걸어요.",
        "th" to "วันฝนตกแค่กางร่มเดินเล่นก็ทำให้ใจเบาลงได้บ้าง วันนี้ลองเดินช้า ๆ ดูนะ แล้วจะรู้สึกได้ถึงอากาศเย็น ๆ",
        "ru" to "Запах дождя на сухой земле называется петрикор, и появляется он из масел, которые растения выделяют в засуху.",
        "de" to "Der Geruch von Regen auf trockener Erde heißt Petrichor und entsteht aus Ölen, die Pflanzen in Trockenheit abgeben.",
        "ar" to "رائحة المطر على التراب الجاف تسمى بتريكور، وتأتي من زيوت تفرزها النباتات في فترات الجفاف الطويلة.",
        "en" to "The smell of rain on dry earth is called petrichor, and it comes from plant oils released during dry spells into the soil.",
    )

    private val shippedLanguages = listOf("zh", "zh-rTW", "ja", "ko", "th", "ru", "de", "ar", "en")

    @Test
    fun `every shipped language sample fits two lines after enforcement`() {
        shippedLanguages.forEach { language ->
            val sample = requireNotNull(longSamples[language]) { "missing sample for $language" }
            val enforced = DailyQuoteLength.enforce(sample, language)
            assertTrue("$language 仍然超过两行：$enforced", DailyQuoteLength.fitsTwoLines(enforced))
            assertTrue(
                "$language 字数仍然超过上限：$enforced",
                DailyQuoteLength.contentCharCount(enforced) <= DailyQuoteLength.maxCharsFor(language),
            )
            assertTrue("$language 被切成了空串", enforced.isNotBlank())
            assertTrue("$language 结果不该比原文更长", enforced.length <= sample.length)
        }
    }

    @Test
    fun `character budgets match the product spec per language group`() {
        assertEquals(24, DailyQuoteLength.maxCharsFor("zh"))
        assertEquals(24, DailyQuoteLength.maxCharsFor("zh-rTW"))
        assertEquals(26, DailyQuoteLength.maxCharsFor("ja"))
        assertEquals(26, DailyQuoteLength.maxCharsFor("ko"))
        assertEquals(56, DailyQuoteLength.maxCharsFor("en"))
        assertEquals(56, DailyQuoteLength.maxCharsFor("ru"))
        assertEquals(56, DailyQuoteLength.maxCharsFor("de"))
        assertEquals(56, DailyQuoteLength.maxCharsFor("th"))
        assertEquals(56, DailyQuoteLength.maxCharsFor("ar"))
    }

    @Test
    fun `display width counts cjk as double and latin as single`() {
        assertEquals(4, DailyQuoteLength.displayUnits("你好"))
        assertEquals(5, DailyQuoteLength.displayUnits("hello"))
        assertEquals(2, DailyQuoteLength.displayUnits("🐎"))
        assertTrue(DailyQuoteLength.displayUnits("中a") > DailyQuoteLength.displayUnits("aa"))
    }

    @Test
    fun `cjk detection follows the shipped locale set`() {
        assertTrue(DailyQuoteLength.isCjkLanguage("zh"))
        assertTrue(DailyQuoteLength.isCjkLanguage("ja"))
        assertTrue(DailyQuoteLength.isCjkLanguage("ko"))
        assertFalse(DailyQuoteLength.isCjkLanguage("en"))
        assertFalse(DailyQuoteLength.isCjkLanguage("ru"))
        assertFalse(DailyQuoteLength.isCjkLanguage("th"))
        assertFalse(DailyQuoteLength.isCjkLanguage("ar"))
    }

    @Test
    fun `short text is returned untouched`() {
        val short = "今日大雪，宜围炉。"
        assertEquals(short, DailyQuoteLength.enforce(short, "zh"))
        val english = "Rain smells like petrichor."
        assertEquals(english, DailyQuoteLength.enforce(english, "en"))
    }

    @Test
    fun `latin text is cut on a word boundary not mid word`() {
        val long = "The quiet hour before sunrise belongs to bakers, nurses and night shift drivers, " +
            "who know the streets better than anyone asleep in a warm bed."
        val enforced = DailyQuoteLength.enforce(long, "en")

        assertTrue(DailyQuoteLength.fitsTwoLines(enforced))
        assertFalse("不能以空格结尾", enforced.endsWith(" "))
        // 结尾必须是完整单词：原文按空格切开后应能对上
        val lastWord = enforced.substringAfterLast(' ')
        assertTrue("切在了半个词上：$enforced", long.split(' ').any { it.trim(',', '.') == lastWord })
    }

    @Test
    fun `surrogate pairs are never split`() {
        val emoji = "🐎".repeat(30)
        val enforced = DailyQuoteLength.enforce(emoji, "zh")
        assertFalse(
            "结尾是高代理，说明 emoji 被劈成两半了",
            enforced.isNotEmpty() && Character.isHighSurrogate(enforced.last()),
        )
        // 每个代理对都完整
        var index = 0
        while (index < enforced.length) {
            val codePoint = Character.codePointAt(enforced, index)
            assertTrue(codePoint > 0)
            index += Character.charCount(codePoint)
        }
        assertEquals(0, enforced.length % 2)
    }

    @Test
    fun `language names drive the prompt wording`() {
        val names = shippedLanguages.map { DailyQuoteLength.languageName(it) }
        assertEquals(
            listOf("Chinese", "Chinese", "Japanese", "Korean", "Thai", "Russian", "German", "Arabic", "English"),
            names,
        )
    }

    @Test
    fun `content char count ignores punctuation and spaces`() {
        assertEquals(6, DailyQuoteLength.contentCharCount("你好，世界！"))
        assertEquals(3, DailyQuoteLength.contentCharCount("a b, c."))
        assertEquals(0, DailyQuoteLength.contentCharCount("，。"))
        assertTrue(DailyQuoteLength.isCjkLanguage(Locale.SIMPLIFIED_CHINESE.language))
    }
}
