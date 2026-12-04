package me.rerere.rikkahub.data.ai.mcp

import io.modelcontextprotocol.kotlin.sdk.types.Tool
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-056：目录只能写回「产生它的那条连接」。
 *
 * 这些用例覆盖的是提交前的身份核对，而不是分页本身（分页见 `McpToolCatalogTest`）：
 * 换地址、换认证、禁用、删除之后，旧连接晚到的 `tools/list` 一律不能落库；
 * 同一连接正常刷新时，用户已有的开关与审批策略必须保留。
 */
class McpToolCatalogCommitTest {
    private val config = McpServerConfig.StreamableHTTPServer(
        commonOptions = McpCommonOptions(
            name = "demo",
            tools = listOf(
                McpTool(name = "search", description = "old", enable = false, needsApproval = true),
                McpTool(name = "gone", description = "removed upstream"),
            ),
        ),
        url = "https://example.com/mcp",
    )

    private fun tool(name: String, description: String = "server") =
        Tool(name = name, description = description, inputSchema = ToolSchema())

    @Test
    fun `same connection merges catalog and keeps user switches`() {
        val merged = mergeToolCatalogInto(
            stored = config,
            expected = config.connectionKey(),
            serverTools = listOf(tool("search", "new"), tool("fresh")),
        )

        assertNotNull(merged)
        val mergedConfig = requireNotNull(merged)
        assertTrue(mergedConfig.connectionKey() == config.connectionKey())
        val tools = mergedConfig.commonOptions.tools
        assertEquals(listOf("search", "fresh"), tools.map { it.name })
        assertEquals(false, tools[0].enable)
        assertEquals(true, tools[0].needsApproval)
        assertEquals("new", tools[0].description)
        assertEquals(true, tools[1].enable)
        assertEquals(false, tools[1].needsApproval)
    }

    @Test
    fun `removed upstream tool disappears from the persisted catalog`() {
        val merged = requireNotNull(
            mergeToolCatalogInto(config, config.connectionKey(), listOf(tool("search")))
        )
        assertEquals(listOf("search"), merged.commonOptions.tools.map { it.name })
    }

    @Test
    fun `endpoint change rejects the old connection's catalog`() {
        val newAddress = config.copy(url = "https://example.com/other")
        assertNull(mergeToolCatalogInto(config, newAddress.connectionKey(), listOf(tool("search"))))
    }

    @Test
    fun `credential change rejects the old connection's catalog`() {
        val newHeaders = config.copy(
            commonOptions = config.commonOptions.copy(
                headers = listOf("Authorization" to "Bearer new-token")
            )
        )
        assertNull(mergeToolCatalogInto(config, newHeaders.connectionKey(), listOf(tool("search"))))
    }

    @Test
    fun `disabled or deleted server receives nothing`() {
        val disabled = config.copy(commonOptions = config.commonOptions.copy(enable = false))
        assertNull(mergeToolCatalogInto(disabled, disabled.connectionKey(), listOf(tool("search"))))
        assertNull(mergeToolCatalogInto(null, config.connectionKey(), listOf(tool("search"))))
    }

    @Test
    fun `transport change rejects the catalog from the previous transport`() {
        val streamableKey = config.connectionKey()
        val sse = McpServerConfig.SseTransportServer(
            id = config.id,
            commonOptions = config.commonOptions,
            url = config.url,
        )
        assertNull(mergeToolCatalogInto(config, sse.connectionKey(), listOf(tool("search"))))
        assertEquals("streamable_http", streamableKey.transportType)
    }
}
