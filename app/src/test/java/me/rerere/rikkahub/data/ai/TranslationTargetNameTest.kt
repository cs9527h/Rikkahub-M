package me.rerere.rikkahub.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * 回归上游 92a2ca626：翻译提示词的目标语言必须传英文语言名，不能传 locale 代码。
 * 意大利语代码 `it` 会被模型当成英文代词，译文仍是英语或夹带多余说明。
 *
 * 说明：`getDisplayName` 对带地区的 locale 会返回 “Italian (Italy)” 这类带括号的结果，
 * 这是 Java/ICU 的正常行为；这里断言前缀，既钉住“不是代码”，也不绑死括号内容。
 */
class TranslationTargetNameTest {

    @Test
    fun `italian target is spelled out instead of its locale code`() {
        assertEquals("Italian", Locale.ITALIAN.translationTargetName())
        assertTrue(
            "带地区的意大利语也应给出语言名：" + Locale.ITALY.translationTargetName(),
            Locale.ITALY.translationTargetName().startsWith("Italian"),
        )
        assertNotEquals("it", Locale.ITALY.translationTargetName())
    }

    @Test
    fun `language name follows the language rather than the region`() {
        assertEquals("English", Locale.ENGLISH.translationTargetName())
        assertEquals("Chinese", Locale.CHINESE.translationTargetName())
        assertEquals("Portuguese", Locale("pt").translationTargetName())
        assertTrue(
            "巴西葡萄牙语不应退回代码 pt：" + Locale("pt", "BR").translationTargetName(),
            Locale("pt", "BR").translationTargetName().startsWith("Portuguese"),
        )
    }
}
