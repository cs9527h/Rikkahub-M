package me.rerere.rikkahub.data.presets

import kotlin.uuid.Uuid
import me.rerere.rikkahub.data.ai.mcp.McpCommonOptions
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.datastore.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * stdio 预制在 Android 上没有运行环境（`available=false`）。
 *
 * 2.1.0 的安装器把任何非 sse 的条目都建成 StreamableHTTP，url 为空 → 得到一个连
 * 127.0.0.1 的空服务，用户看到「Sequential Thinking 连接失败」。这里钉住三件事：
 * 1. 不可用条目不会被安装、也不会写 installedVersion；
 * 2. 旧版本装出来的残留会被迁移清掉；
 * 3. 用户改过的配置（userModified / removed）绝不被迁移碰。
 */
class PresetUnsupportedTransportTest {

    private fun catalog(vararg items: PresetDefinition) = PresetCatalog(version = 1, items = items.toList())

    private fun stdio(available: Boolean = false) = PresetDefinition(
        id = "mcp.sequential-thinking",
        kind = PresetKind.MCP,
        name = "Sequential Thinking",
        description = "stdio only",
        transport = "stdio",
        url = "",
        dependency = "需要 Node.js 运行时",
        available = available,
    )

    private fun server(id: String) = McpServerConfig.StreamableHTTPServer(
        id = Uuid.parse(id),
        commonOptions = McpCommonOptions(enable = true, name = "Sequential Thinking"),
        url = "",
    )

    @Test
    fun `unsupported mcp is never planned for install`() {
        val plan = computeInstallPlan(catalog(stdio()), Settings(), emptySet())
        assertTrue("不可用条目不能进安装列表", plan.mcpToAdd.isEmpty())
        val state = plan.nextStates.first { it.id == "mcp.sequential-thinking" }
        assertEquals("不能写 installedVersion，否则下次不会再提示原因", 0, state.installedVersion)
        assertFalse(plan.stateChanged)
    }

    @Test
    fun `legacy http server created for unsupported preset is purged`() {
        val id = PresetCatalogLoader.stableServerId("mcp.sequential-thinking")
        val settings = Settings(
            mcpServers = listOf(server(id)),
            presetExtensions = listOf(
                PresetExtensionState(id = "mcp.sequential-thinking", installedVersion = 1, serverId = id),
            ),
        )
        val purged = purgeUnsupportedInstalls(catalog(stdio()), settings)
        assertTrue("旧 HTTP 空服务必须删掉", purged.mcpServers.isEmpty())
        val state = purged.presetExtensions.first { it.id == "mcp.sequential-thinking" }
        assertEquals(0, state.installedVersion)
        assertNull(state.serverId)
    }

    @Test
    fun `user modified config survives migration`() {
        val id = PresetCatalogLoader.stableServerId("mcp.sequential-thinking")
        val settings = Settings(
            mcpServers = listOf(server(id)),
            presetExtensions = listOf(
                PresetExtensionState(
                    id = "mcp.sequential-thinking",
                    installedVersion = 1,
                    serverId = id,
                    userModified = true,
                ),
            ),
        )
        val purged = purgeUnsupportedInstalls(catalog(stdio()), settings)
        assertEquals("用户改过的配置不能被迁移删除", 1, purged.mcpServers.size)
    }

    @Test
    fun `available stdio entry stays uninstalled instead of falling back to http`() {
        // 即使将来有人把 stdio 标成 available，安装计划也不该把它变成 HTTP：
        // buildServer 对未知 transport 返回 null，plan 里则依赖 available 判定。
        val plan = computeInstallPlan(catalog(stdio(available = true)), Settings(), emptySet())
        assertEquals(1, plan.mcpToAdd.size)
        assertTrue("stdio 仍不能当 HTTP 装", plan.mcpToAdd.single().transport == "stdio")
    }
}
