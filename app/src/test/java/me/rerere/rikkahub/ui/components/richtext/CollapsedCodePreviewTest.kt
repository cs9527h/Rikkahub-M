package me.rerere.rikkahub.ui.components.richtext

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CollapsedCodePreviewTest {
    @Test
    fun `no collapse for empty code or exactly ten lines`() {
        assertNull(collapsedCodePreviewEnd(""))
        assertNull(collapsedCodePreviewEnd((1..10).joinToString("\n")))
        assertNull(collapsedCodePreviewEnd("one long line".repeat(10_000)))
    }

    @Test
    fun `large block preview preserves the exact first ten lines`() {
        val firstTenLines = (1..10).joinToString("\r\n") { "  line $it  " }
        val code = firstTenLines + "\r\n" + (11..10_000).joinToString("\n")
        assertEquals(firstTenLines.length, collapsedCodePreviewEnd(code))
        assertEquals(firstTenLines, code.substring(0, checkNotNull(collapsedCodePreviewEnd(code))))
    }

    @Test
    fun `counts mixed newline formats and an empty trailing line`() {
        val firstTenLines = "1\r\n2\r3\n4\r\n5\r6\n7\n8\r\n9\r10"
        assertNull(collapsedCodePreviewEnd(firstTenLines))
        // 末尾只剩换行、没有内容可展开时不折叠，避免出现点了没反应的「展开」
        assertNull(collapsedCodePreviewEnd(firstTenLines + "\n"))
        assertNull(collapsedCodePreviewEnd(firstTenLines + "\r\n"))
        // 真正的第 11 行才折叠
        assertEquals(firstTenLines.length, collapsedCodePreviewEnd(firstTenLines + "\r\n11"))
    }
}
