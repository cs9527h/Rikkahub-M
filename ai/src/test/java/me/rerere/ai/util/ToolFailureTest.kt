package me.rerere.ai.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ToolFailureTest {

    @Test
    fun `exception message and stack frames never reach the model`() {
        val error = RuntimeException(
            "HTTP 500 body={\"secret\":\"sk-live-abc\"} url=https://api.example.com/v1?key=sk-live-abc path=/data/user/0/me.rerere/files/secret.db",
        )
        val message = toolFailureMessage("mcp__server__search", error)

        assertFalse(message.contains("sk-live-abc"))
        assertFalse(message.contains("api.example.com"))
        assertFalse(message.contains("/data/user/0"))
        assertFalse(message.contains("at me.rerere"))
        assertFalse(message.contains("\n"))
        assertTrue(message.startsWith("""Tool "mcp__server__search" failed: unexpected error."""))
        assertTrue(message.contains("type=RuntimeException"))
    }

    @Test
    fun `authorization failures tell the caller to re-authorize`() {
        val message = toolFailureMessage("lookup", HttpException("401 unauthorized", statusCode = 401))
        assertTrue(message.contains("authorization required"))
        assertTrue(message.contains("HTTP 401"))
        assertTrue(message.contains("re-authorize"))
        assertTrue(message.contains("type=HttpException"))
    }

    @Test
    fun `zero quota rate limit is not presented as transient`() {
        val message = toolFailureMessage(
            "lookup",
            HttpException("0/0", statusCode = 429, retryable = false),
        )
        assertTrue(message.contains("rate limited"))
        assertTrue(message.contains("will not help"))
        assertFalse(message.contains("Wait for the rate limit window"))
    }

    @Test
    fun `network and timeout failures are classified without host names`() {
        val timeout = toolFailureMessage("fetch", SocketTimeoutException("timed out connecting to internal.example.com"))
        assertTrue(timeout.contains("timed out"))
        assertFalse(timeout.contains("internal.example.com"))

        val dns = toolFailureMessage("fetch", UnknownHostException("internal.example.com"))
        assertTrue(dns.contains("network unreachable"))
        assertFalse(dns.contains("internal.example.com"))
        assertTrue(dns.contains("type=UnknownHostException"))
    }

    @Test
    fun `invalid arguments are distinguished from server failures`() {
        val invalid = toolFailureMessage("run", IllegalArgumentException("bad json: {\"path\":\"/etc/passwd\"}"))
        assertTrue(invalid.contains("invalid arguments"))
        assertFalse(invalid.contains("/etc/passwd"))

        val server = toolFailureMessage("run", HttpException("boom", statusCode = 503))
        assertTrue(server.contains("server error"))
        assertTrue(server.contains("HTTP 503"))
    }

    @Test
    fun `mcp unavailable points at reconnecting instead of echoing the exception`() {
        val message = mcpUnavailableMessage("mcp__server__search")
        assertTrue(message.contains("mcp__server__search"))
        assertTrue(message.contains("MCP server is not connected"))
        assertTrue(message.contains("Reconnect"))
        assertFalse(message.contains("Exception"))
    }

    @Test
    fun `unknown tool names are replaced and output stays bounded`() {
        val message = toolFailureMessage(
            "bad name/../../x<script>${"a".repeat(200)}",
            RuntimeException("x".repeat(10_000)),
        )
        assertTrue(message.contains("""Tool "tool" failed"""))
        assertFalse(message.contains("<script>"))
        assertTrue(message.length <= 320)
    }

    @Test
    fun `message is stable and does not vary with exception text`() {
        val first = toolFailureMessage("run", RuntimeException("first secret A"))
        val second = toolFailureMessage("run", RuntimeException("second secret B"))
        assertTrue(first == second)
    }
}
