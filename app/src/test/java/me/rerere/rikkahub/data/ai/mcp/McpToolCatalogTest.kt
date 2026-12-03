package me.rerere.rikkahub.data.ai.mcp

import io.modelcontextprotocol.kotlin.sdk.types.ListToolsResult
import io.modelcontextprotocol.kotlin.sdk.types.Tool
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class McpToolCatalogTest {
    @Test
    fun listsSinglePageWithoutSendingACursor() = runTest {
        val first = tool("first")
        val catalog = loadMcpToolCatalog { request ->
            assertEquals(null, request.params)
            ListToolsResult(tools = listOf(first))
        }
        assertEquals(listOf(first), catalog)
    }

    @Test
    fun followsOpaqueCursorsThroughEmptyPagesInOrder() = runTest {
        val first = tool("first")
        val second = tool("second")
        val cursors = mutableListOf<String?>()
        val catalog = loadMcpToolCatalog { request ->
            val cursor = request.params?.cursor
            cursors += cursor
            when (cursor) {
                null -> ListToolsResult(tools = listOf(first), nextCursor = "continue+/=")
                "continue+/=" -> ListToolsResult(tools = emptyList(), nextCursor = "")
                "" -> ListToolsResult(tools = listOf(first.copy(description = "duplicate"), second))
                else -> error("Unexpected cursor")
            }
        }

        assertEquals(listOf(null, "continue+/=", ""), cursors)
        assertEquals(listOf(first, second), catalog)
    }

    @Test
    fun stopsACursorCycleWithoutReturningAPartialCatalog() = runTest {
        val cursors = mutableListOf<String?>()
        val failure = runCatching {
            loadMcpToolCatalog { request ->
                val cursor = request.params?.cursor
                cursors += cursor
                ListToolsResult(
                    tools = listOf(tool("tool-${cursors.size}")),
                    nextCursor = if (cursor == "page-2") "page-3" else "page-2",
                )
            }
        }.exceptionOrNull()

        assertEquals(listOf(null, "page-2", "page-3"), cursors)
        assertTrue(failure is IllegalStateException)
        assertEquals("MCP tool list returned a repeated cursor", failure?.message)
    }

    @Test
    fun boundsACatalogThatNeverTerminatesWithUniqueCursors() = runTest {
        var requests = 0
        val failure = runCatching {
            loadMcpToolCatalog {
                requests++
                ListToolsResult(tools = emptyList(), nextCursor = "page-$requests")
            }
        }.exceptionOrNull()

        assertEquals(256, requests)
        assertTrue(failure is IllegalStateException)
        assertEquals("MCP tool list exceeded the pagination limit", failure?.message)
    }

    @Test
    fun laterFailureOrCancellationIsPropagatedUnchanged() = runTest {
        val probes = listOf(IOException("offline"), CancellationException("left settings"))
        for (expected in probes) {
            val failure = runCatching {
                loadMcpToolCatalog { request ->
                    if (request.params?.cursor != null) throw expected
                    ListToolsResult(tools = listOf(tool("first")), nextCursor = "page-2")
                }
            }.exceptionOrNull()

            assertSame(expected, failure)
        }
    }

    @Test
    fun catalogFromOldEndpointOrTransportCannotReplaceTheNewCatalog() {
        val connected = server()
        val newEndpoint = connected.copy(url = "https://second.example.test/mcp")
        val newTransport = McpServerConfig.SseTransportServer(
            id = connected.id,
            url = connected.url,
            commonOptions = connected.commonOptions,
        )
        val response = listOf(tool("obsolete"))
        assertNull(newEndpoint.withDiscoveredTools(connected, response))
        assertNull(newTransport.withDiscoveredTools(connected, response))
    }

    @Test
    fun catalogFromOldCredentialsCannotReplaceTheNewCatalog() {
        val connected = server()
        val newHeaders = connected.copy(
            commonOptions = connected.commonOptions.copy(headers = listOf("Authorization" to "Bearer new")),
        )
        val authorized = connected.copy(
            commonOptions = connected.commonOptions.copy(oauth = McpOAuthState(enabled = true, accessToken = "old")),
        )
        val refreshed = authorized.copy(
            commonOptions = authorized.commonOptions.copy(oauth = McpOAuthState(enabled = true, accessToken = "new")),
        )
        val response = listOf(tool("obsolete"))
        assertNull(newHeaders.withDiscoveredTools(connected, response))
        assertNull(refreshed.withDiscoveredTools(authorized, response))
    }

    @Test
    fun disabledAndDifferentServersCannotReceiveTheCatalog() {
        val connected = server()
        val disabled = connected.copy(commonOptions = connected.commonOptions.copy(enable = false))
        val unnamed = connected.copy(commonOptions = connected.commonOptions.copy(name = " "))
        val replacement = server()
        val response = listOf(tool("obsolete"))
        assertNull(disabled.withDiscoveredTools(connected, response))
        assertNull(unnamed.withDiscoveredTools(connected, response))
        assertNull(replacement.withDiscoveredTools(connected, response))
    }

    @Test
    fun currentCatalogPreservesTheLatestToolSwitchAndApprovalWhenItPublishes() {
        val connected = server()
        val configured = connected.copy(commonOptions = connected.commonOptions.copy(
            tools = listOf(
                McpTool(name = "existing", description = "before", enable = false, needsApproval = true),
                McpTool(name = "removed"),
            ),
        ))
        val updated = requireNotNull(configured.withDiscoveredTools(
            connected,
            listOf(tool("existing").copy(description = "after"), tool("added")),
        ))
        val (existing, added) = updated.commonOptions.tools
        assertEquals(configured.connectionKey(), updated.connectionKey())
        assertEquals(listOf("existing", "added"), updated.commonOptions.tools.map { it.name })
        assertEquals("after", existing.description)
        assertFalse(existing.enable)
        assertTrue(existing.needsApproval)
        assertTrue(added.enable)
    }

    private fun server() = McpServerConfig.StreamableHTTPServer(
        commonOptions = McpCommonOptions(name = "Synthetic MCP"),
        url = "https://first.example.test/mcp",
    )

    private fun tool(name: String): Tool = Tool(name = name, inputSchema = ToolSchema())
}
