package me.rerere.ai.util

import java.net.SocketTimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolFailureSummaryTest {
    @Test
    fun `round trips an authorization failure into reason action and type`() {
        val summary = parseToolFailureSummary(
            toolFailureMessage("mcp__notes__search", HttpException("401 unauthorized", statusCode = 401))
        )
        requireNotNull(summary)
        assertEquals("mcp__notes__search", summary.toolName)
        assertTrue(summary.reason.contains("401"))
        assertTrue(summary.action.contains("re-authorize"))
        assertEquals("HttpException", summary.type)
        // 原始 message 不进入展示字段，避免把供应商响应体或路径带到 UI
        assertTrue(!summary.reason.contains("unauthorized\""))
    }

    @Test
    fun `keeps timeout classification readable`() {
        val summary = parseToolFailureSummary(
            toolFailureMessage("fetch", SocketTimeoutException("timed out on 10.0.0.2"))
        )
        requireNotNull(summary)
        assertEquals("timed out", summary.reason)
        assertEquals("SocketTimeoutException", summary.type)
        assertTrue(summary.action.startsWith("Retry once"))
    }

    @Test
    fun `returns null for truncated or foreign text`() {
        assertNull(parseToolFailureSummary("Tool \"fetch\" failed: timed out. Retry once; if it repeats, the network"))
        assertNull(parseToolFailureSummary("Tool failed"))
        assertNull(parseToolFailureSummary(""))
        assertNull(parseToolFailureSummary("Everything is fine"))
    }

    @Test
    fun `rejects a message with no action part`() {
        assertNull(parseToolFailureSummary("Tool \"fetch\" failed: timed out [type=SocketTimeoutException]"))
    }

    @Test
    fun `does not accept a tool name outside our generated charset`() {
        assertNull(
            parseToolFailureSummary(
                "Tool \"bad name\" failed: timed out. Retry once; if it repeats, the network or server is too slow. [type=SocketTimeoutException]"
            )
        )
    }
}
