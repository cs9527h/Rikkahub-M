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
