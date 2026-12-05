package me.rerere.rikkahub.data.presets

import me.rerere.rikkahub.data.ai.mcp.McpCommonOptions
import me.rerere.rikkahub.data.ai.mcp.McpPresetAuth
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.ai.mcp.serverUrl
import me.rerere.rikkahub.data.datastore.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * 2.1.0 真实反馈驱动的预制扩展策略回归：
 * 默认/可选分层、不可用项清理、GitHub 认证迁移、只动未修改配置。
 */
class PresetStrategyTest {

    private fun catalog(vararg items: PresetDefinition) = PresetCatalog(version = 2, items = items.toList())

    private fun skill(
        id: String,
        name: String,
        install: PresetInstall = PresetInstall.DEFAULT,
        version: Int = 1,
    ) = PresetDefinition(
        id = id,
        kind = PresetKind.SKILL,
        name = name,
        description = "d",
        skillName = name,
        install = install,
        version = version,
    )

    private fun mcp(
        id: String,
        url: String = "https://example.com/mcp",
        install: PresetInstall = PresetInstall.DEFAULT,
        version: Int = 1,
        legacyUrls: List<String> = emptyList(),
        auth: PresetAuth = PresetAuth.NONE,
        authHeader: String? = null,
        authPrefix: String = "",
        authQueryParam: String? = null,
        authUrlTemplate: String? = null,
        authOptional: Boolean = false,
    ) = PresetDefinition(
        id = id,
        kind = PresetKind.MCP,
        name = id,
        description = "d",
        transport = "streamable_http",
        url = url,
        install = install,
        version = version,
        legacyUrls = legacyUrls,
        auth = auth,
        authHeader = authHeader,
        authPrefix = authPrefix,
        authQueryParam = authQueryParam,
        authUrlTemplate = authUrlTemplate,
        authOptional = authOptional,
    )

    private fun server(
        presetId: String,
        url: String,
        headers: List<Pair<String, String>> = emptyList(),
        presetAuth: McpPresetAuth? = null,
    ) = McpServerConfig.StreamableHTTPServer(
        id = Uuid.parse(PresetCatalogLoader.stableServerId(presetId)),
        commonOptions = McpCommonOptions(name = presetId, headers = headers, presetAuth = presetAuth),
        url = url,
    )

    @Test
    fun `optional skill is not installed before user opts in`() {
        val plan = computeInstallPlan(
            catalog(skill("skill.weread", "weread", install = PresetInstall.OPTIONAL)),
            Settings(),
            existingSkills = emptySet(),
        )
        assertTrue("可选安装项默认不能落文件", plan.skillsToInstall.isEmpty())
        assertEquals(0, plan.nextStates.first { it.id == "skill.weread" }.installedVersion)
        assertFalse(plan.nextStates.first { it.id == "skill.weread" }.disabled)
    }

    @Test
    fun `optional mcp is not added before user opts in`() {
        val plan = computeInstallPlan(
            catalog(mcp("mcp.github", install = PresetInstall.OPTIONAL, auth = PresetAuth.PAT)),
            Settings(),
            existingSkills = emptySet(),
        )
        assertTrue("可选安装 MCP 默认不能建服务", plan.mcpToAdd.isEmpty())
    }

    @Test
    fun `opting in installs optional item`() {
        val settings = Settings(
            presetExtensions = listOf(PresetExtensionState(id = "skill.weread", optedIn = true)),
        )
        val plan = computeInstallPlan(
            catalog(skill("skill.weread", "weread", install = PresetInstall.OPTIONAL)),
            settings,
            existingSkills = emptySet(),
        )
        assertEquals(listOf("skill.weread"), plan.skillsToInstall.map { it.id })
    }

    @Test
    fun `legacy optional mcp is disabled but its config is kept`() {
        val item = mcp("mcp.github", install = PresetInstall.OPTIONAL, version = 2, auth = PresetAuth.PAT)
        val oldServer = server("mcp.github", "https://api.githubcopilot.com/mcp/")
        val settings = Settings(
            mcpServers = listOf(oldServer),
            presetExtensions = listOf(
                PresetExtensionState(
                    id = "mcp.github",
                    installedVersion = 1,
                    serverId = oldServer.id.toString(),
                ),
            ),
        )
        val plan = computeInstallPlan(catalog(item), settings, emptySet())

        assertTrue("升级后可选 MCP 必须停止连接", "mcp.github" in plan.disabledIds)
        assertTrue("不能把用户已有配置删掉", plan.mcpRemovals.isEmpty())
        val state = plan.nextStates.first { it.id == "mcp.github" }
        assertTrue(state.disabled)
        assertEquals("保留 serverId 才能恢复", oldServer.id.toString(), state.serverId)
    }

    @Test
    fun `retired sequential thinking shell is removed only when untouched`() {
        val retiredId = PresetCatalogLoader.stableServerId("mcp.sequential-thinking")
        val emptyShell = McpServerConfig.StreamableHTTPServer(
            id = Uuid.parse(retiredId),
            commonOptions = McpCommonOptions(name = "顺序思考"),
            url = "",
        )
        val plan = computeInstallPlan(catalog(), Settings(mcpServers = listOf(emptyShell)), emptySet())
        assertTrue("空地址的 Sequential Thinking 必须清理", retiredId in plan.mcpRemovals)
    }

    @Test
    fun `retired shell with user headers is left alone`() {
        val retiredId = PresetCatalogLoader.stableServerId("mcp.sequential-thinking")
        val userTouched = McpServerConfig.StreamableHTTPServer(
            id = Uuid.parse(retiredId),
            commonOptions = McpCommonOptions(
                name = "顺序思考",
                headers = listOf("X-My-Header" to "1"),
            ),
            url = "",
        )
        val plan = computeInstallPlan(catalog(), Settings(mcpServers = listOf(userTouched)), emptySet())
        assertTrue("用户加过请求头的配置不能删", plan.mcpRemovals.isEmpty())
    }

    @Test
    fun `github mcp upgrades to Authorization header auth`() {
        val item = mcp(
            id = "mcp.github",
            url = "https://api.githubcopilot.com/mcp/",
            install = PresetInstall.OPTIONAL,
            version = 2,
            legacyUrls = listOf("https://api.githubcopilot.com/mcp/"),
            auth = PresetAuth.PAT,
            authHeader = "Authorization",
            authPrefix = "Bearer ",
        )
        val oldServer = server("mcp.github", "https://api.githubcopilot.com/mcp/")
        val settings = Settings(
            mcpServers = listOf(oldServer),
            presetExtensions = listOf(
                PresetExtensionState(
                    id = "mcp.github",
                    installedVersion = 1,
                    optedIn = true,
                    serverId = oldServer.id.toString(),
                ),
            ),
        )
        val plan = computeInstallPlan(catalog(item), settings, emptySet())
        assertEquals(listOf("mcp.github"), plan.mcpUpgrades.map { it.id })

        val upgraded = upgradePresetServer(oldServer, item)
        val auth = upgraded.commonOptions.presetAuth
        assertNotNull("升级必须写入结构化认证信息", auth)
        assertEquals(McpPresetAuth.MODE_PAT, auth!!.mode)
        assertEquals("Authorization", auth.headerName)
        assertEquals("Bearer ", auth.headerPrefix)
        assertEquals("https://api.githubcopilot.com/mcp/", upgraded.serverUrl)
    }

    @Test
    fun `user modified github server is never overwritten`() {
        val item = mcp(
            id = "mcp.github",
            url = "https://api.githubcopilot.com/mcp/",
            install = PresetInstall.OPTIONAL,
            version = 2,
            legacyUrls = listOf("https://api.githubcopilot.com/mcp/"),
            auth = PresetAuth.PAT,
            authHeader = "Authorization",
            authPrefix = "Bearer ",
        )
        val custom = server(
            "mcp.github",
            "https://my-proxy.example.com/mcp",
            headers = listOf("X-Tenant" to "mine"),
        )
        val settings = Settings(
            mcpServers = listOf(custom),
            presetExtensions = listOf(
                PresetExtensionState(
                    id = "mcp.github",
                    installedVersion = 1,
                    optedIn = true,
                    userModified = true,
                    serverId = custom.id.toString(),
                ),
            ),
        )
        val plan = computeInstallPlan(catalog(item), settings, emptySet())
        assertTrue("用户改过的服务不能进升级队列", plan.mcpUpgrades.isEmpty())
    }

    @Test
    fun `catalog parses install tier and auth injection fields`() {
        val raw = """
            {
              "version": 2,
              "items": [
                {
                  "id": "mcp.github",
                  "kind": "mcp",
                  "name": "GitHub MCP",
                  "description": "d",
                  "transport": "streamable_http",
                  "url": "https://api.githubcopilot.com/mcp/",
                  "install": "optional",
                  "auth": "pat",
                  "authHeader": "Authorization",
                  "authPrefix": "Bearer "
                }
              ]
            }
        """.trimIndent()
        val item = PresetCatalogLoader.parse(raw).items.single()
        assertTrue(item.isOptional)
        assertEquals(PresetAuth.PAT, item.auth)
        assertEquals("Authorization", item.authHeader)
        assertEquals("Bearer ", item.authPrefix)
    }

    @Test
    fun `removed optional mcp is not resurrected by upgrade`() {
        // 场景三：用户删过的预制项，升级/重启都不能复活（不落服务、不补记录为已装）。
        val item = mcp("mcp.github", install = PresetInstall.OPTIONAL, version = 2, auth = PresetAuth.PAT)
        val removedId = PresetCatalogLoader.stableServerId("mcp.github")
        val settings = Settings(
            presetExtensions = listOf(
                PresetExtensionState(id = "mcp.github", removed = true, serverId = removedId),
            ),
        )
        val plan = computeInstallPlan(catalog(item), settings, emptySet())
        assertTrue("已删除的 MCP 不能重新加入安装计划", plan.mcpToAdd.isEmpty())
        assertTrue(plan.nextStates.first { it.id == "mcp.github" }.removed)
    }

    @Test
    fun `untouched legacy optional mcp is disabled but its config survives migration`() {
        // 场景一：2.1.0 装过、用户没改过的旧预制配置，迁移只断开连接并修正结构，不删除。
        val item = mcp(
            "mcp.exa",
            install = PresetInstall.OPTIONAL,
            version = 2,
            auth = PresetAuth.API_KEY,
            authQueryParam = "exaApiKey",
        )
        val legacy = server("mcp.exa", "https://mcp.exa.ai/mcp")
        val settings = Settings(
            mcpServers = listOf(legacy),
            presetExtensions = listOf(
                PresetExtensionState(
                    id = "mcp.exa",
                    installedVersion = 1,
                    optedIn = true,
                    serverId = legacy.id.toString(),
                ),
            ),
        )
        val plan = computeInstallPlan(catalog(item), settings, emptySet())
        assertTrue("未改过的旧可选项必须断开连接", "mcp.exa" in plan.disabledIds)
        assertTrue("配置本身不能被清理", plan.mcpRemovals.isEmpty())
    }

    @Test
    fun `user touched legacy preset server is preserved as-is`() {
        // 场景二：用户改过地址或加过请求头的旧预制配置，迁移一律不动。
        val item = mcp("mcp.exa", install = PresetInstall.OPTIONAL, version = 2, auth = PresetAuth.API_KEY)
        val custom = server(
            "mcp.exa",
            "https://my-proxy.example.com/mcp",
            headers = listOf("X-Tenant" to "mine"),
        )
        val settings = Settings(
            mcpServers = listOf(custom),
            presetExtensions = listOf(
                PresetExtensionState(
                    id = "mcp.exa",
                    installedVersion = 1,
                    optedIn = true,
                    userModified = true,
                    serverId = custom.id.toString(),
                ),
            ),
        )
        val plan = computeInstallPlan(catalog(item), settings, emptySet())
        assertTrue("用户改过的服务不能进升级队列", plan.mcpUpgrades.isEmpty())
        assertTrue("用户改过的服务不能被清理", plan.mcpRemovals.isEmpty())
    }

    @Test
    fun `preset auth maps credential requirements`() {
        val required = mcp(
            id = "mcp.github",
            install = PresetInstall.OPTIONAL,
            auth = PresetAuth.PAT,
            authHeader = "Authorization",
            authPrefix = "Bearer ",
        ).toPresetAuth(null)
        assertTrue(required.needsCredential)
        assertFalse(required.hasCredential)

        val keyless = mcp(
            id = "mcp.firecrawl",
            install = PresetInstall.OPTIONAL,
            auth = PresetAuth.API_KEY,
            authUrlTemplate = "https://mcp.firecrawl.dev/{key}/v2/mcp",
            authOptional = true,
        ).toPresetAuth(null)
        assertFalse("有 keyless 额度的服务不强制填 Key", keyless.needsCredential)

        assertNull(mcp("mcp.context7").toPresetAuth(null).credential)
        assertEquals("none", mcp("mcp.context7").toPresetAuth(null).mode)
    }
}
