package me.rerere.rikkahub.data.ai.mcp

import io.modelcontextprotocol.kotlin.sdk.types.Tool

/**
 * 把一次 `tools/list` 的结果合并进当前设置里的同一台服务器。
 *
 * RM-056：目录是「某个连接」的产物，不是「某个 server id」的产物。endpoint、传输类型或凭据改过之后，
 * 旧连接晚到的分页结果仍然带着同一个 id，如果直接按 id 写回，就会把新服务的工具表覆盖成旧服务的内容；
 * 手动刷新时更糟——旧 SDK 客户端的结果会被当成了新配置的目录。
 *
 * 因此提交前先核对连接身份 [expected]：
 * - 服务器已被删除、被禁用 → 不写（`null`）；
 * - 地址/传输/凭据与这次连接不一致 → 不写（`null`）；
 * - 同一连接 → 合并工具表，保留用户已有的开关与审批策略。
 *
 * 返回 `null` 表示这次目录已经过期，调用方必须原样保留设置，并且不能把它当作会话的最新配置。
 */
internal fun mergeToolCatalogInto(
    stored: McpServerConfig?,
    expected: McpConnectionKey,
    serverTools: List<Tool>,
): McpServerConfig? {
    if (stored == null) return null
    if (!stored.commonOptions.enable) return null
    if (stored.connectionKey() != expected) return null
    val tools = mergeTools(stored.commonOptions.tools, serverTools)
    return stored.clone(commonOptions = stored.commonOptions.copy(tools = tools))
}

/**
 * 按工具名合并：已有工具只更新描述与 Schema，保留 `enable` / `needsApproval`；
 * 服务端消失的工具随之移除，新工具默认可开关。
 */
internal fun mergeTools(storedTools: List<McpTool>, serverTools: List<Tool>): List<McpTool> {
    val toolsByName = storedTools.associateBy { it.name }
    return serverTools.map { serverTool ->
        toolsByName[serverTool.name]?.copy(
            description = serverTool.description,
            inputSchema = serverTool.inputSchema.toSchema(),
        ) ?: McpTool(
            name = serverTool.name,
            description = serverTool.description,
            enable = true,
            inputSchema = serverTool.inputSchema.toSchema(),
        )
    }
}
