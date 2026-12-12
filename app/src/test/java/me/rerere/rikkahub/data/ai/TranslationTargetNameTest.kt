package me.rerere.rikkahub.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.util.Locale

/**
 * 回归上游 92a2ca626：翻译提示词的目标语言必须传英文语言名，不能传 locale 代码。
 * 意大利语代码 `it` 会被模型当成英文代词，译文仍是英语或夹带多余说明。
 */
class TranslationTargetNameTest {

    @Test
    fun `italian target is spelled out instead of its locale code`() {
        assertEquals("Italian", Locale.ITALY.translationTargetName())
        assertEquals("Italian", Locale.ITALIAN.translationTargetName())
        assertNotEquals("it", Locale.ITALY.translationTargetName())
    }

    @Test
    fun `language name follows the language rather than the region`() {
        assertEquals("English", Locale.US.translationTargetName())
        assertEquals("Chinese", Locale.SIMPLIFIED_CHINESE.translationTargetName())
        assertEquals("Portuguese", Locale("pt", "BR").translationTargetName())
    }
}
