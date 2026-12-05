package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.mcp.McpConfigIssue
import me.rerere.rikkahub.data.ai.mcp.McpErrorCode
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.ai.mcp.McpStatus
import me.rerere.rikkahub.ui.theme.extendColors

/**
 * 连接状态 ↔ 界面文案/颜色。
 *
 * 硬规则：只有 [McpStatus.Connected] 用绿色。开关打开、授权中、待配置都不是“已连接”。
 */
@Composable
internal fun mcpStatusLabel(config: McpServerConfig, status: McpStatus): String = when (status) {
    McpStatus.Connected -> stringResource(R.string.setting_mcp_status_connected)
    McpStatus.Connecting -> stringResource(R.string.setting_mcp_status_connecting)
    is McpStatus.Reconnecting -> stringResource(
        R.string.setting_mcp_status_reconnecting,
        status.attempt,
        status.maxAttempts,
    )

    McpStatus.Authorizing -> stringResource(R.string.setting_mcp_status_authorizing)
    McpStatus.NeedsAuthorization -> stringResource(R.string.setting_mcp_status_needs_auth)
    McpStatus.Disabled -> stringResource(R.string.setting_mcp_status_disabled)
    McpStatus.Idle -> stringResource(R.string.setting_mcp_status_idle)
    is McpStatus.NotConfigured -> stringResource(
        when (status.issue) {
            McpConfigIssue.MISSING_URL, McpConfigIssue.INVALID_URL ->
                R.string.setting_mcp_status_not_configured_url

            McpConfigIssue.MISSING_CREDENTIAL ->
                R.string.setting_mcp_status_not_configured_credential

            McpConfigIssue.UNSUPPORTED_RUNTIME ->
                R.string.setting_mcp_status_not_configured_runtime

            McpConfigIssue.COVERED_BY_NATIVE ->
                R.string.setting_mcp_status_not_configured_native
        }
    )

    is McpStatus.Error -> mcpErrorActionLabel(status.code)
}

/** 错误只展示可操作的本地化提示；原始异常放在“技术详情”里。 */
@Composable
internal fun mcpErrorActionLabel(code: McpErrorCode): String = stringResource(
    when (code) {
        McpErrorCode.UNAUTHORIZED -> R.string.setting_mcp_error_unauthorized
        McpErrorCode.INVALID_URL -> R.string.setting_mcp_error_invalid_url
        McpErrorCode.NETWORK -> R.string.setting_mcp_error_network
        McpErrorCode.TIMEOUT -> R.string.setting_mcp_error_timeout
        McpErrorCode.HTTP -> R.string.setting_mcp_error_http
        McpErrorCode.PROTOCOL -> R.string.setting_mcp_error_protocol
        McpErrorCode.INSECURE_TRANSPORT -> R.string.setting_mcp_error_insecure
        McpErrorCode.OAUTH_NOT_SUPPORTED -> R.string.setting_mcp_error_oauth_unsupported
        McpErrorCode.MISSING_RUNTIME, McpErrorCode.UNKNOWN -> R.string.setting_mcp_error_unknown
    }
)

@Composable
internal fun mcpStatusColor(status: McpStatus): Color = when (status) {
    McpStatus.Connected -> MaterialTheme.extendColors.green6
    McpStatus.Connecting, McpStatus.Authorizing, is McpStatus.Reconnecting ->
        MaterialTheme.colorScheme.primary

    McpStatus.NeedsAuthorization, is McpStatus.NotConfigured ->
        MaterialTheme.colorScheme.tertiary

    is McpStatus.Error -> MaterialTheme.colorScheme.error
    McpStatus.Disabled, McpStatus.Idle -> MaterialTheme.colorScheme.outline
}
