package me.rerere.rikkahub.data.ai.diagnostics

import me.rerere.ai.ui.UIMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PromptPrefixAuditTest {
    @Test
    fun `identical requests have no divergence`() {
        val messages = listOf(UIMessage.system("stable"), UIMessage.user("hello"))
        val report = PromptPrefixAudit.compare(
            PromptPrefixAudit.fingerprint(messages),
            PromptPrefixAudit.fingerprint(messages),
        )
        assertNull(report.firstDivergence)
        assertEquals(2, report.commonPrefix)
        assertEquals(report.previousHash, report.currentHash)
    }

    @Test
    fun `appending a message diverges only after the previous request`() {
        val first = listOf(UIMessage.system("stable"), UIMessage.user("one"))
        val second = first + UIMessage.assistant("two")
        val report = PromptPrefixAudit.compare(
            PromptPrefixAudit.fingerprint(first),
            PromptPrefixAudit.fingerprint(second),
        )
        assertEquals(2, report.firstDivergence)
        assertEquals(2, report.commonPrefix)
        assertEquals(3, report.currentMessages)
    }

    @Test
    fun `changing the system prefix is reported at index zero and leaks no text`() {
        val first = listOf(UIMessage.system("private system text"), UIMessage.user("q"))
        val second = listOf(UIMessage.system("private system text changed"), UIMessage.user("q"))
        val report = PromptPrefixAudit.compare(
            PromptPrefixAudit.fingerprint(first),
            PromptPrefixAudit.fingerprint(second),
        )
        assertEquals(0, report.firstDivergence)
        assertEquals("0:SYSTEM:1:19", report.structure.first())
        assertFalse(report.structure.joinToString().contains("private"))
        assertFalse(report.previousHash.contains("private"))
    }
}
