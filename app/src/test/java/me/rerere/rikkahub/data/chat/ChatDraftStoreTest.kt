package me.rerere.rikkahub.data.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 草稿只保留真正的输入：空白等于没写，超长按上限截断而不是整段丢弃。
 * 这些边界决定「进程被杀后回来还剩什么」，不依赖 Android，直接跑 JVM 单测。
 */
class ChatDraftStoreTest {

    @Test
    fun blankDraftIsTreatedAsAbsent() {
        assertNull(sanitizeDraft(""))
        assertNull(sanitizeDraft("   "))
        assertNull(sanitizeDraft("\n\n\t "))
    }

    @Test
    fun normalDraftIsKeptVerbatim() {
        val text = "帮我写一段 Kotlin 协程的说明\n第二行"
        assertEquals(text, sanitizeDraft(text))
    }

    @Test
    fun overlongDraftIsTruncatedNotDropped() {
        val text = "字".repeat(MAX_DRAFT_LENGTH + 500)
        val clean = sanitizeDraft(text)

        assertEquals(MAX_DRAFT_LENGTH, clean!!.length)
        // 保留前面内容，不能因为超长就整段不存
        assertEquals(text.take(MAX_DRAFT_LENGTH), clean)
    }

    @Test
    fun draftAtTheLimitIsUntouched() {
        val text = "a".repeat(MAX_DRAFT_LENGTH)
        assertEquals(text, sanitizeDraft(text))
    }
}
