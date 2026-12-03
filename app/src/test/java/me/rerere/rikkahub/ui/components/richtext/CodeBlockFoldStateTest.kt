package me.rerere.rikkahub.ui.components.richtext

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeBlockFoldStateTest {
    @Test
    fun `line count follows the rendered lines`() {
        assertEquals(1, codeBlockLineCount(""))
        assertEquals(1, codeBlockLineCount("one line"))
        assertEquals(2, codeBlockLineCount("a\nb"))
        assertEquals(3, codeBlockLineCount("a\r\nb\rc"))
    }

    @Test
    fun `blocks at or below the threshold are not folded`() {
        val tenLines = codeBlockFoldState((1..10).joinToString("\n") { "line $it" })
        assertEquals(10, tenLines.totalLines)
        assertFalse(tenLines.isFoldable)
        assertNull(tenLines.previewEnd)
        assertEquals(0, tenLines.hiddenLines)

        val elevenLines = codeBlockFoldState((1..11).joinToString("\n") { "line $it" })
        assertEquals(11, elevenLines.totalLines)
        assertTrue(elevenLines.isFoldable)
        assertEquals(1, elevenLines.hiddenLines)
        assertEquals((1..10).joinToString("\n") { "line $it" }.length, elevenLines.previewEnd)
    }

    @Test
    fun `threshold is a parameter so a caller can pick another N`() {
        val code = (1..5).joinToString("\n")
        val fold = codeBlockFoldState(code, collapseLines = 3)
        assertTrue(fold.isFoldable)
        assertEquals(3, fold.collapseLines)
        assertEquals(2, fold.hiddenLines)
        assertEquals((1..3).joinToString("\n").length, fold.previewEnd)
    }

    @Test
    fun `collapsed preview keeps the original bytes of the first lines`() {
        val firstTen = (1..10).joinToString("\r\n") { "  val item$it = $it  " }
        val code = firstTen + "\r\n" + (11..2_000).joinToString("\n") { "line $it" }
        val fold = codeBlockFoldState(code)
        assertEquals(firstTen.length, fold.previewEnd)
        assertEquals(firstTen, code.substring(0, checkNotNull(fold.previewEnd)))
        assertEquals(2_000 - 10, fold.hiddenLines)
    }

    @Test
    fun `trailing newlines alone do not create a fold button`() {
        val firstTen = (1..10).joinToString("\n") { "line $it" }
        assertNull(collapsedCodePreviewEnd(firstTen + "\n"))
        assertNull(collapsedCodePreviewEnd(firstTen + "\r\n\r\n"))
        // 有真实内容的第 11 行才算折叠
        assertTrue(collapsedCodePreviewEnd(firstTen + "\nline 11") != null)
    }

    @Test
    fun `trailing blank lines do not create a fold button but inner ones count`() {
        val ten = (1..10).joinToString("\n") { "line $it" }
        assertFalse(codeBlockFoldState(ten + "\n\n\n").isFoldable)

        val withBlankTail = codeBlockFoldState(ten + "\n\nfoo\nbar")
        assertTrue(withBlankTail.isFoldable)
        assertEquals(13, withBlankTail.totalLines)
        assertEquals(3, withBlankTail.hiddenLines)
    }

    @Test
    fun `single line blocks never fold no matter how long`() {
        val fold = codeBlockFoldState("val x = \"" + "y".repeat(10_000) + "\"")
        assertEquals(1, fold.totalLines)
        assertFalse(fold.isFoldable)
    }
}
