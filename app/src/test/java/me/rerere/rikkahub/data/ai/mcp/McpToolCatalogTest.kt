package me.rerere.rikkahub.data.ai.mcp

import io.modelcontextprotocol.kotlin.sdk.types.ListToolsResult
import io.modelcontextprotocol.kotlin.sdk.types.Tool
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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

    private fun tool(name: String): Tool = Tool(name = name, inputSchema = ToolSchema())
}
