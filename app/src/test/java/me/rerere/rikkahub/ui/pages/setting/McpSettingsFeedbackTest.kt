package me.rerere.rikkahub.ui.pages.setting

import me.rerere.rikkahub.data.ai.mcp.McpCommonOptions
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.ai.mcp.McpStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpSettingsFeedbackTest {
    @Test fun removedDisabledAndUnnamedRowsIgnoreLateRefreshAndAuthorizationFeedback() {
        val removed = server("Removed")
        val disabling = server("Disabled")
        val unnamed = server(" ")
        val connected = server("Connected")
        val staleRuntime = mapOf(
            removed.id to McpStatus.Connecting,
            disabling.id to McpStatus.NeedsAuthorization,
            unnamed.id to McpStatus.Reconnecting(1, 5),
            connected.id to McpStatus.Connected,
        )
        val beforeSettingsChange = McpSettingsFeedback(listOf(removed, disabling, connected), staleRuntime)
        assertTrue(beforeSettingsChange.refreshing)
        assertEquals(McpStatus.NeedsAuthorization, beforeSettingsChange.statusOf(disabling.id))

        val disabled = disabling.copy(commonOptions = disabling.commonOptions.copy(enable = false))
        val changed = McpSettingsFeedback(listOf(disabled, unnamed, connected), staleRuntime)
        assertFalse(changed.refreshing)
        assertEquals(McpStatus.Idle, changed.statusOf(removed.id))
        assertEquals(McpStatus.Idle, changed.statusOf(disabled.id))
        assertEquals(McpStatus.Idle, changed.statusOf(unnamed.id))
        assertEquals(McpStatus.Connected, changed.statusOf(connected.id))
    }

    @Test fun actualActiveRefreshAndTerminalStatusStillReachScreen() {
        val server = server("Demo MCP")
        val configs = listOf(server)
        val connecting = McpSettingsFeedback(configs, mapOf(server.id to McpStatus.Connecting))
        assertTrue(connecting.refreshing)
        assertEquals(McpStatus.Connecting, connecting.statusOf(server.id))

        val reconnecting = McpSettingsFeedback(configs, mapOf(server.id to McpStatus.Reconnecting(1, 5)))
        assertTrue(reconnecting.refreshing)

        val failure = McpStatus.Error("synthetic connection failed")
        val completed = McpSettingsFeedback(configs, mapOf(server.id to failure))
        assertFalse(completed.refreshing)
        assertEquals(failure, completed.statusOf(server.id))
    }

    private fun server(name: String) = McpServerConfig.StreamableHTTPServer(
        commonOptions = McpCommonOptions(name = name),
    )
}
