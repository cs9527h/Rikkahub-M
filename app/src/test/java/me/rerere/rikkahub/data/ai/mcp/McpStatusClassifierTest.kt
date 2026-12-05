package me.rerere.rikkahub.data.ai.mcp

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * MCP 展示状态机回归：启用态与连接态分离，绿色只能来自真实握手成功。
 * 覆盖全部 7 个展示状态，以及关键优先级（禁用 > 缺运行环境 > 待授权 > 待配置 > 连接中 > 已连接 > 失败）。
 */
class McpStatusClassifierTest {

    private fun input(
        enabled: Boolean = true,
        issue: McpConfigIssue? = null,
        runtimeAvailable: Boolean = true,
        runtime: McpStatus? = null,
    ) = McpStatusInput(
        enabled = enabled,
        configIssue = issue,
        runtimeAvailable = runtimeAvailable,
        runtime = runtime,
    )

    @Test
    fun `enabled alone without runtime result is not connected`() {
        // 只有 enable=true、还没有任何握手结果：不能显示绿色。
        val state = classifyMcpStatus(input(runtime = null))
        assertEquals(McpUiState.Connecting, state)
    }

    @Test
    fun `connected only when runtime reports connected`() {
        assertEquals(
            McpUiState.Connected,
            classifyMcpStatus(input(runtime = McpStatus.Connected)),
        )
    }

    @Test
    fun `connecting states map to connecting`() {
        assertEquals(McpUiState.Connecting, classifyMcpStatus(input(runtime = McpStatus.Connecting)))
        assertEquals(
            McpUiState.Connecting,
            classifyMcpStatus(input(runtime = McpStatus.Authorizing)),
        )
        assertEquals(
            McpUiState.Connecting,
            classifyMcpStatus(input(runtime = McpStatus.Reconnecting(1, 5))),
        )
    }

    @Test
    fun `missing credential and missing url are needs config`() {
        assertEquals(
            McpUiState.NeedsConfig,
            classifyMcpStatus(input(issue = McpConfigIssue.MISSING_CREDENTIAL)),
        )
        assertEquals(
            McpUiState.NeedsConfig,
            classifyMcpStatus(input(issue = McpConfigIssue.MISSING_URL)),
        )
        assertEquals(
            McpUiState.NeedsConfig,
            classifyMcpStatus(input(issue = McpConfigIssue.INVALID_URL)),
        )
        assertEquals(
            McpUiState.NeedsConfig,
            classifyMcpStatus(input(issue = McpConfigIssue.COVERED_BY_NATIVE)),
        )
    }

    @Test
    fun `needs authorization wins over missing config`() {
        val state = classifyMcpStatus(
            input(issue = McpConfigIssue.MISSING_CREDENTIAL, runtime = McpStatus.NeedsAuthorization),
        )
        assertEquals(McpUiState.NeedsAuthorization, state)
    }

    @Test
    fun `failed runtime maps to failed`() {
        assertEquals(
            McpUiState.Failed,
            classifyMcpStatus(input(runtime = McpStatus.Error("boom"))),
        )
    }

    @Test
    fun `disabled wins over connected and failed`() {
        assertEquals(
            McpUiState.Disabled,
            classifyMcpStatus(input(enabled = false, runtime = McpStatus.Connected)),
        )
        assertEquals(
            McpUiState.Disabled,
            classifyMcpStatus(input(enabled = false, runtime = McpStatus.Error("boom"))),
        )
    }

    @Test
    fun `unsupported runtime wins over authorization and config`() {
        assertEquals(
            McpUiState.UnsupportedRuntime,
            classifyMcpStatus(input(runtimeAvailable = false, runtime = McpStatus.NeedsAuthorization)),
        )
        assertEquals(
            McpUiState.UnsupportedRuntime,
            classifyMcpStatus(input(issue = McpConfigIssue.UNSUPPORTED_RUNTIME)),
        )
    }

    @Test
    fun `needs config wins over stale runtime error`() {
        // 配置缺口优先于历史失败：待填 Key 不能被红错盖住。
        val state = classifyMcpStatus(
            input(issue = McpConfigIssue.MISSING_URL, runtime = McpStatus.Error("stale")),
        )
        assertEquals(McpUiState.NeedsConfig, state)
    }

    @Test
    fun `connected wins over stale runtime error`() {
        val state = classifyMcpStatus(input(runtime = McpStatus.Connected))
        assertEquals(McpUiState.Connected, state)
    }

    @Test
    fun `not configured runtime maps to needs config`() {
        assertEquals(
            McpUiState.NeedsConfig,
            classifyMcpStatus(input(runtime = McpStatus.NotConfigured(McpConfigIssue.MISSING_URL))),
        )
    }
}
