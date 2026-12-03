package me.rerere.rikkahub.ui.components.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SelectedMessageQuoteTest {
    @Test
    fun extractingInEitherDirectionPreservesWhitespaceAndLineEndings() {
        val source = "ignored\u0020  hello\r\nworld  tail"
        val start = "ignored ".length
        val end = source.indexOf("tail")
        assertEquals("  hello\r\nworld  ", selectedMessageQuote(source, start, end))
        assertEquals("  hello\r\nworld  ", selectedMessageQuote(source, end, start))
    }

    @Test
    fun emptyInvalidAndBlankRangesDoNotQuoteAnything() {
        val source = "abc  def"
        assertNull(selectedMessageQuote(source, 1, 1))
        assertNull(selectedMessageQuote(source, -1, 3))
        assertNull(selectedMessageQuote(source, 2, source.length + 1))
        assertNull(selectedMessageQuote(source, 3, 5))
    }

    @Test
    fun neverQuotesHalfAnEmoji() {
        val source = "a🙂b"
        assertEquals("🙂", selectedMessageQuote(source, 1, 3))
        assertNull(selectedMessageQuote(source, 2, 3))
        assertNull(selectedMessageQuote(source, 0, 2))
    }
}
