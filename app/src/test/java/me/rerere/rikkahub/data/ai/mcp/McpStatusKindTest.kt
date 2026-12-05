package me.rerere.rikkahub.data.ai.mcp

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.uuid.Uuid

class McpStatusKindTest {
    @Test
    fun `only a real connection is connected`() {
        assertEquals(McpStatusKind.CONNECTED, McpStatus.Connected.kind(enabled = true))
        assertEquals(McpStatusKind.NOT_CONNECTED, McpStatus.Idle.kind(enabled = true))
        assertEquals(McpStatusKind.NEEDS_AUTH, McpStatus.NeedsAuthorization.kind(enabled = true))
        assertEquals(
            McpStatusKind.NOT_CONFIGURED,
            McpStatus.NotConfigured(McpConfigIssue.MISSING_CREDENTIAL).kind(enabled = true),
        )
        assertEquals(McpStatusKind.FAILED, McpStatus.Error("boom").kind(enabled = true))
        assertEquals(McpStatusKind.CONNECTING, McpStatus.Reconnecting(1, 5).kind(enabled = true))
    }

    @Test
    fun `disabled overrides any previous connection result`() {
        assertEquals(McpStatusKind.DISABLED, McpStatus.Connected.kind(enabled = false))
        assertEquals(McpStatusKind.DISABLED, McpStatus.Error("boom").kind(enabled = false))
    }

    @Test
    fun `unsupported runtime is a not configured state rather than a failure`() {
        assertEquals(
            McpStatusKind.NOT_CONFIGURED,
            McpStatus.NotConfigured(McpConfigIssue.UNSUPPORTED_RUNTIME).kind(enabled = true),
        )
    }

    @Test
    fun `all seven status buckets are covered`() {
        // 已连接
        assertEquals(McpStatusKind.CONNECTED, McpStatus.Connected.kind(enabled = true))
        // 连接中（含授权中 / 重连中）
        assertEquals(McpStatusKind.CONNECTING, McpStatus.Connecting.kind(enabled = true))
        assertEquals(McpStatusKind.CONNECTING, McpStatus.Authorizing.kind(enabled = true))
        // 待授权
        assertEquals(McpStatusKind.NEEDS_AUTH, McpStatus.NeedsAuthorization.kind(enabled = true))
        // 待配置（缺地址 / 凭据）
        assertEquals(
            McpStatusKind.NOT_CONFIGURED,
            McpStatus.NotConfigured(McpConfigIssue.MISSING_URL).kind(enabled = true),
        )
        // 失败
        assertEquals(McpStatusKind.FAILED, McpStatus.Error("boom").kind(enabled = true))
        // 缺运行环境
        assertEquals(
            McpStatusKind.NOT_CONFIGURED,
            McpStatus.NotConfigured(McpConfigIssue.UNSUPPORTED_RUNTIME).kind(enabled = true),
        )
        // 已禁用
        assertEquals(McpStatusKind.DISABLED, McpStatus.Disabled.kind(enabled = false))
    }

    @Test
    fun `401 is classified as unauthorized for pat and api key servers`() {
        val error = McpStatus.Error.from(IllegalStateException("HTTP 401 Unauthorized"))
        assertEquals(McpErrorCode.UNAUTHORIZED, error.code)
    }

    @Test
    fun `network and timeout are distinguished`() {
        assertEquals(
            McpErrorCode.TIMEOUT,
            McpStatus.Error.from(IllegalStateException("Request timeout")).code,
        )
        assertEquals(
            McpErrorCode.NETWORK,
            McpStatus.Error.from(IllegalStateException("Unable to resolve host mcp.example.com")).code,
        )
    }

    @Test
    fun `oauth without dynamic registration is actionable`() {
        val error = McpStatus.Error.from(
            IllegalStateException("授权服务器不支持动态注册，且未预配置 client_id")
        )
        assertEquals(McpErrorCode.OAUTH_NOT_SUPPORTED, error.code)
    }

    @Test
    fun `blank url is not connected at all`() {
        val config = McpServerConfig.StreamableHTTPServer(
            id = Uuid.parse("00000000-0000-0000-0000-000000000001"),
            commonOptions = McpCommonOptions(name = "broken"),
            url = "",
        )
        assertEquals(McpConfigIssue.MISSING_URL, config.configIssue())
    }

    @Test
    fun `non http scheme is rejected before dialing`() {
        val config = McpServerConfig.StreamableHTTPServer(
            id = Uuid.parse("00000000-0000-0000-0000-000000000002"),
            commonOptions = McpCommonOptions(name = "ssh"),
            url = "ftp://example.com/mcp",
        )
        assertEquals(McpConfigIssue.INVALID_URL, config.configIssue())
    }
}
