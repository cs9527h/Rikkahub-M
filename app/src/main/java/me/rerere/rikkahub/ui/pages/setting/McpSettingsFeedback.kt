package me.rerere.rikkahub.ui.pages.setting

import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.ai.mcp.McpStatus
import me.rerere.rikkahub.data.ai.mcp.McpStatusInput
import me.rerere.rikkahub.data.ai.mcp.McpUiState
import me.rerere.rikkahub.data.ai.mcp.classifyMcpStatus
import me.rerere.rikkahub.data.ai.mcp.runtimeAvailable
import kotlin.uuid.Uuid

/**
 * 设置页的状态汇总：把配置开关、配置完整性与连接层最近结果交给纯函数状态机
 * [classifyMcpStatus] 判定，界面只负责按 [McpUiState] 出文案与颜色。
 */
internal class McpSettingsFeedback(
    configs: List<McpServerConfig>,
    runtimeStatuses: Map<Uuid, McpStatus>,
) {
    private val activeStatuses = buildMap {
        for (config in configs) {
            if (config.commonOptions.enable && config.commonOptions.name.isNotBlank()) {
                runtimeStatuses[config.id]?.let { put(config.id, it) }
            }
        }
    }

    val refreshing: Boolean
        get() = activeStatuses.values.any { it == McpStatus.Connecting || it is McpStatus.Reconnecting }

    fun runtimeStatusOf(id: Uuid): McpStatus? = activeStatuses[id]

    fun uiStateOf(config: McpServerConfig): McpUiState = classifyMcpStatus(
        McpStatusInput(
            enabled = config.commonOptions.enable,
            configIssue = config.configIssue(),
            runtimeAvailable = config.runtimeAvailable(),
            runtime = activeStatuses[config.id],
        ),
    )
}
