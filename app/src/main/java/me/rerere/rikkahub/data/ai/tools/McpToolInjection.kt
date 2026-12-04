package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.mcp.McpTool
import me.rerere.rikkahub.data.model.Assistant
import kotlin.uuid.Uuid

/**
 * MCP 工具注入策略。
 *
 * 工具定义是 system 请求里最贵的一部分：每个 MCP 工具都带完整 JSON Schema。
 * - 少量工具（<= [FULL_INJECTION_LIMIT]）：全部注入，和原来一样，只是排序稳定，便于命中前缀缓存。
 * - 大量工具：只注入两个元工具（搜索 + 调用），工具定义按需发现。
 *
 * 这是纯函数，便于单测；阈值调大即等于关闭按需模式（兼容回退）。
 */
object McpToolInjectionPolicy {
    const val FULL_INJECTION_LIMIT = 40

    enum class Mode { FULL, ON_DEMAND }

    fun mode(toolCount: Int): Mode =
        if (toolCount <= FULL_INJECTION_LIMIT) Mode.FULL else Mode.ON_DEMAND

    /** 稳定排序：先服务器名再工具名；避免 MCP 返回顺序变化破坏历史缓存前缀。 */
    fun <T> stableOrder(
        tools: List<T>,
        serverName: (T) -> String,
        toolName: (T) -> String,
    ): List<T> = tools.sortedWith(compareBy(serverName, toolName))
}

internal const val MCP_SEARCH_TOOL = "mcp_search_tools"
internal const val MCP_CALL_TOOL = "mcp_call_tool"

/** 按需模式下的两个元工具。返回的搜索结果是裁剪过的摘要，不返回完整 schema。 */
internal fun buildMcpOnDemandTools(
    listTools: () -> List<Triple<Uuid, String, McpTool>>,
    callTool: suspend (serverId: Uuid, toolName: String, args: JsonObject) -> List<UIMessagePart>,
): List<Tool> {
    val search = Tool(
        name = MCP_SEARCH_TOOL,
        description = "在已启用的 MCP 服务器里搜索工具。返回匹配的工具全名（mcp__server__tool）与简介，再用 $MCP_CALL_TOOL 调用。",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("query", buildJsonObject { put("type", "string"); put("description", "关键词，留空列出全部") })
                    put("limit", buildJsonObject { put("type", "integer"); put("description", "默认 15，最大 40") })
                },
                required = listOf("query"),
            )
        },
        execute = {
            val obj = it.jsonObject
            val query = (obj["query"] as? JsonPrimitive)?.content.orEmpty().lowercase()
            val limit = ((obj["limit"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 15).coerceIn(1, 40)
            val hits = listTools()
                .filter { (_, _, tool) ->
                    query.isBlank() ||
                        tool.name.lowercase().contains(query) ||
                        (tool.description ?: "").lowercase().contains(query)
                }
                .take(limit)
                .map { (_, server, tool) ->
                    buildJsonObject {
                        put("name", "mcp__${server}__${tool.name}")
                        put("server", server)
                        put("description", (tool.description ?: "").take(200))
                    }
                }
            listOf(UIMessagePart.Text(buildJsonObject {
                put("count", hits.size)
                put("tools", kotlinx.serialization.json.JsonArray(hits))
            }.toString()))
        },
    )

    val call = Tool(
        name = MCP_CALL_TOOL,
        description = "调用一个 MCP 工具。tool 传 $MCP_SEARCH_TOOL 返回的 name（mcp__server__tool），arguments 是该工具的参数对象。",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("tool", buildJsonObject { put("type", "string"); put("description", "mcp__server__tool") })
                    put("arguments", buildJsonObject { put("type", "object"); put("description", "工具参数") })
                },
                required = listOf("tool"),
            )
        },
        // 外部 MCP 工具可能写库、发消息或改账号：统一走审批，宁可多一次确认
        needsApproval = { true },
        sideEffects = true,
        execute = {
            val obj = it.jsonObject
            val full = (obj["tool"] as? JsonPrimitive)?.content.orEmpty()
            val args = obj["arguments"]?.jsonObject ?: JsonObject(emptyMap())
            val match = listTools().firstOrNull { (_, server, tool) -> full == "mcp__${server}__${tool.name}" }
            if (match == null) {
                listOf(UIMessagePart.Text("""{"error":"unknown_tool","message":"没有找到 $full，请先调用 $MCP_SEARCH_TOOL"}"""))
            } else {
                callTool(match.first, match.third.name, args)
            }
        },
    )
    return listOf(search, call)
}

/** 便捷构造：从 McpManager 拉当前助手的工具快照。 */
internal fun buildMcpOnDemandTools(
    mcpManager: McpManager,
    assistant: Assistant,
): List<Tool> = buildMcpOnDemandTools(
    listTools = { mcpManager.getAllAvailableTools(assistant) },
    callTool = { serverId, toolName, args -> mcpManager.callTool(serverId, toolName, args) },
)
