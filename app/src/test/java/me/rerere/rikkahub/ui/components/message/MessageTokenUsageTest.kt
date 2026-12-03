package me.rerere.rikkahub.ui.components.message

import me.rerere.ai.core.TokenUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class MessageTokenUsageTest {
    @Test
    fun `no reported usage is unknown, not an estimated or zero count`() {
        assertNull(selectRecordedMessageTokenUsage(null, null, 3))
    }

    @Test
    fun `an explicit recorded zero stays distinct from unknown`() {
        val reportedZero = TokenUsage()
        val selection = checkNotNull(selectRecordedMessageTokenUsage(reportedZero, null, 1))
        assertSame(reportedZero, selection.total)
        assertSame(reportedZero, selection.lastReportedContext)
    }

    @Test
    fun `the most recent reported context does not use a larger accumulated total`() {
        val total = TokenUsage(promptTokens = 20_000, completionTokens = 333, cachedTokens = 2_000)
        val lastReported = TokenUsage(promptTokens = 4_321, completionTokens = 43, cachedTokens = 1_000)
        val selection = checkNotNull(selectRecordedMessageTokenUsage(total, lastReported, 3))
        assertSame(total, selection.total)
        assertSame(lastReported, selection.lastReportedContext)
        assertEquals(4_364, selection.lastReportedContext?.let { it.promptTokens + it.completionTokens })
    }

    @Test
    fun `old cumulative multi-step usage is not represented as a per-request context`() {
        val total = TokenUsage(promptTokens = 12_000, completionTokens = 130)
        val selection = checkNotNull(selectRecordedMessageTokenUsage(total, null, 2))
        assertSame(total, selection.total)
        assertNull(selection.lastReportedContext)
    }

    @Test
    fun `latest context can be shown without inventing a total`() {
        val reported = TokenUsage(promptTokens = 10)
        val selection = checkNotNull(selectRecordedMessageTokenUsage(null, reported, 2))
        assertNull(selection.total)
        assertSame(reported, selection.lastReportedContext)
    }

    @Test
    fun `only a known single step can use a legacy total for context`() {
        val total = TokenUsage(promptTokens = 10, completionTokens = 4)
        assertSame(total, selectRecordedMessageTokenUsage(total, null, 1)?.lastReportedContext)
        val unknownSteps = checkNotNull(selectRecordedMessageTokenUsage(total, null, null))
        assertSame(total, unknownSteps.total)
        assertNull(unknownSteps.lastReportedContext)
    }
}
