package me.rerere.rikkahub.ui.pages.setting

import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.ai.mcp.McpStatus
import kotlin.uuid.Uuid

/** The settings screen should not show a runtime status for a row no longer eligible to connect. */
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

    fun statusOf(id: Uuid): McpStatus = activeStatuses[id] ?: McpStatus.Idle
}
