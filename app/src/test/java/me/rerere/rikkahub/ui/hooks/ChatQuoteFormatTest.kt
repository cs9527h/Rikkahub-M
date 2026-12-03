package me.rerere.rikkahub.ui.hooks

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatQuoteFormatTest {
    @Test
    fun `adds markers without changing whitespace or original newline sequences`() {
        val source = "\n  a  \r\n\r\n\tb\rc\n"
        assertEquals("> \n>   a  \r\n> \r\n> \tb\r> c\n> ", formatChatQuote(source))
    }

    @Test
    fun `quotes a single line including exact Unicode and trailing spaces`() {
        val source = "  ${"字".repeat(1_200)}👩‍💻  "
        assertEquals("> $source", formatChatQuote(source))
    }
}
