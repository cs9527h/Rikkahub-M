package me.rerere.rikkahub.data.ai.mcp

import io.modelcontextprotocol.kotlin.sdk.types.ListToolsRequest
import io.modelcontextprotocol.kotlin.sdk.types.ListToolsResult
import io.modelcontextprotocol.kotlin.sdk.types.PaginatedRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.Tool

private const val MAX_TOOL_CATALOG_PAGES = 256

/** Return a complete catalog so a failed page cannot replace the persisted tools. */
internal suspend fun loadMcpToolCatalog(
    listTools: suspend (ListToolsRequest) -> ListToolsResult,
): List<Tool> {
    val toolsByName = linkedMapOf<String, Tool>()
    val requestedCursors = mutableSetOf<String>()
    var cursor: String? = null

    repeat(MAX_TOOL_CATALOG_PAGES) {
        val request = ListToolsRequest(cursor?.let { PaginatedRequestParams(cursor = it) })
        val page = listTools(request)
        page.tools.forEach { toolsByName.putIfAbsent(it.name, it) }
        val next = page.nextCursor ?: return toolsByName.values.toList()
        check(requestedCursors.add(next)) { "MCP tool list returned a repeated cursor" }
        cursor = next
    }

    error("MCP tool list exceeded the pagination limit")
}

/** Only the active configuration for this transport and credentials can accept its tool catalog. */
internal fun McpServerConfig.acceptsCatalogFrom(connection: McpServerConfig): Boolean =
    id == connection.id && commonOptions.enable && commonOptions.name.isNotBlank() &&
        connectionKey() == connection.connectionKey()

internal fun McpServerConfig.withDiscoveredTools(
    connection: McpServerConfig,
    discovered: List<Tool>,
): McpServerConfig? {
    if (!acceptsCatalogFrom(connection)) return null
    val existing = commonOptions.tools.associateBy { it.name }
    val tools = discovered.map { tool ->
        (existing[tool.name] ?: McpTool(name = tool.name)).copy(
            description = tool.description,
            inputSchema = tool.inputSchema.toSchema(),
        )
    }
    return clone(commonOptions = commonOptions.copy(tools = tools))
}
