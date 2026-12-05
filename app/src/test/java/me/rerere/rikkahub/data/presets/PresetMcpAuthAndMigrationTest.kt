package me.rerere.rikkahub.data.presets

import me.rerere.rikkahub.data.ai.mcp.McpCommonOptions
import me.rerere.rikkahub.data.ai.mcp.McpConfigIssue
import me.rerere.rikkahub.data.ai.mcp.McpOAuthState
import me.rerere.rikkahub.data.ai.mcp.McpPresetAuth
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.ai.mcp.configIssue
import me.rerere.rikkahub.data.ai.mcp.missingCredential
import me.rerere.rikkahub.data.ai.mcp.resolvedRequestHeaders
import me.rerere.rikkahub.data.ai.mcp.resolvedUrl
import me.rerere.rikkahub.data.ai.mcp.serverUrl
import me.rerere.rikkahub.data.datastore.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class PresetAuthMappingTest {
    private fun preset(
        id: String = "mcp.exa",
        auth: PresetAuth = PresetAuth.API_KEY,
        header: String? = null,
        prefix: String = "",
        query: String? = null,
        template: String? = null,
        optional: Boolean = false,
    ) = PresetDefinition(
        id = id,
        kind = PresetKind.MCP,
        name = "Demo",
        description = "d",
        transport = "streamable_http",
        url = "https://mcp.example.com/mcp",
        auth = auth,
        authField = "KEY",
        authHeader = header,
        authPrefix = prefix,
        authQueryParam = query,
        authUrlTemplate = template,
        authOptional = optional,
    )

    private fun server(
        url: String = "https://mcp.example.com/mcp",
        auth: McpPresetAuth? = null,
        headers: List<Pair<String, String>> = emptyList(),
    ) = McpServerConfig.StreamableHTTPServer(
        id = Uuid.parse("00000000-0000-0000-0000-000000000123"),
        commonOptions = McpCommonOptions(name = "demo", headers = headers, presetAuth = auth),
        url = url,
    )

    @Test
    fun `pat is mapped to authorization header with prefix`() {
        val auth = preset(auth = PresetAuth.PAT, header = "Authorization", prefix = "Bearer ")
            .toPresetAuth(null)
        assertEquals(McpPresetAuth.MODE_PAT, auth.mode)
        assertEquals("Authorization", auth.headerName)
        assertEquals("Bearer ", auth.headerPrefix)
        assertTrue(auth.needsCredential)
    }

    @Test
    fun `api key query parameter is appended without touching the stored url`() {
        val auth = preset(query = "exaApiKey").toPresetAuth(null).copy(credential = "exa-secret")
        val config = server(auth = auth)

        assertEquals("https://mcp.example.com/mcp?exaApiKey=exa-secret", config.resolvedUrl)
        // 存储地址保持干净，界面不会把密钥当地址展示/复制
        assertEquals("https://mcp.example.com/mcp", config.serverUrl)
        assertFalse(config.missingCredential)
    }

    @Test
    fun `url template is used for path based keys`() {
        val auth = preset(template = "https://mcp.firecrawl.dev/{key}/v2/mcp")
            .toPresetAuth(null)
            .copy(credential = "fc-secret")
        val config = server(auth = auth, url = "https://mcp.firecrawl.dev/v2/mcp")

        assertEquals("https://mcp.firecrawl.dev/fc-secret/v2/mcp", config.resolvedUrl)
    }

    @Test
    fun `missing credential blocks connection`() {
        val config = server(auth = preset(auth = PresetAuth.PAT, header = "Authorization").toPresetAuth(null))
        assertTrue(config.missingCredential)
        assertEquals(McpConfigIssue.MISSING_CREDENTIAL, config.configIssue())
    }

    @Test
    fun `optional credential does not block keyless presets`() {
        val config = server(auth = preset(optional = true, query = "firecrawlApiKey").toPresetAuth(null))
        assertFalse(config.missingCredential)
        assertNull(config.configIssue())
        assertEquals("https://mcp.example.com/mcp", config.resolvedUrl)
    }

    @Test
    fun `preset credential header does not duplicate user authorization`() {
        val auth = preset(auth = PresetAuth.PAT, header = "Authorization", prefix = "Bearer ")
            .toPresetAuth(null)
            .copy(credential = "preset-token")
        val config = server(
            auth = auth,
            headers = listOf("Authorization" to "Bearer user-token"),
        )

        val authorization = config.resolvedRequestHeaders()
            .filter { it.first.equals("Authorization", ignoreCase = true) }
        assertEquals(1, authorization.size)
        assertEquals("Bearer user-token", authorization.single().second)
    }

    @Test
    fun `oauth preset never asks for a static credential`() {
        val auth = preset(auth = PresetAuth.OAUTH).toPresetAuth(null)
        assertFalse(auth.needsCredential)
        assertTrue(auth.allowsOAuth)
    }

    @Test
    fun `toString masks credentials`() {
        val auth = preset(auth = PresetAuth.PAT, header = "Authorization")
            .toPresetAuth(null)
            .copy(credential = "ghp_super_secret_value")
        val text = auth.toString()
        assertFalse(text.contains("ghp_super_secret_value"))
        assertTrue(text.contains("***"))
    }
}

class PresetMigrationTest {
    private fun nativePreset() = PresetDefinition(
        id = "mcp.sequential-thinking",
        kind = PresetKind.MCP,
        name = "顺序思考",
        description = "d",
        transport = "native",
        url = "",
        version = 2,
        coveredByNative = "sequential_thinking",
    )

    private fun promotedPreset() = PresetDefinition(
        id = "mcp.firecrawl",
        kind = PresetKind.MCP,
        name = "Firecrawl",
        description = "d",
        transport = "streamable_http",
        url = "https://mcp.firecrawl.dev/v2/mcp",
        legacyUrls = listOf("https://mcp.firecrawl.dev/mcp", "https://mcp.firecrawl.dev/v2/mcp"),
        version = 2,
        auth = PresetAuth.API_KEY,
        authHeader = "Authorization",
        authPrefix = "Bearer ",
        authOptional = true,
    )

    private fun legacyServer(
        presetId: String,
        url: String,
        oauth: McpOAuthState? = null,
        headers: List<Pair<String, String>> = emptyList(),
    ): McpServerConfig {
        val id = PresetCatalogLoader.stableServerId(presetId)
        return McpServerConfig.StreamableHTTPServer(
            id = Uuid.parse(id),
            commonOptions = McpCommonOptions(name = "legacy", oauth = oauth, headers = headers),
            url = url,
        )
    }

    @Test
    fun `2_1_0 sequential thinking server is removed instead of kept as fake http service`() {
        val item = nativePreset()
        val server = legacyServer(item.id, "")
        val state = PresetExtensionState(
            id = item.id,
            installedVersion = 1,
            serverId = server.id.toString(),
        )
        val plan = computeInstallPlan(
            PresetCatalog(version = 1, items = listOf(item)),
            Settings(mcpServers = listOf(server), presetExtensions = listOf(state)),
            emptySet(),
        )

        assertTrue(server.id.toString() in plan.mcpRemovals)
        assertTrue(plan.mcpToAdd.isEmpty())
        assertEquals(2, plan.nextStates.single().installedVersion)
    }

    @Test
    fun `legacy firecrawl url is corrected and auth spec attached`() {
        val item = promotedPreset()
        val server = legacyServer(item.id, "https://mcp.firecrawl.dev/mcp")
        val migrated = upgradePresetServer(server, item)

        assertEquals("https://mcp.firecrawl.dev/v2/mcp", migrated.serverUrl)
        assertEquals(item.id, migrated.commonOptions.presetAuth?.presetId)
        assertEquals("Authorization", migrated.commonOptions.presetAuth?.headerName)
        assertEquals("Bearer ", migrated.commonOptions.presetAuth?.headerPrefix)
    }

    @Test
    fun `user edited url is never overwritten`() {
        val item = promotedPreset()
        val server = legacyServer(item.id, "https://my-proxy.example.com/mcp")
        val migrated = upgradePresetServer(server, item)

        assertEquals("https://my-proxy.example.com/mcp", migrated.serverUrl)
    }

    @Test
    fun `stale oauth state without token is cleared on pat preset`() {
        val item = PresetDefinition(
            id = "mcp.github",
            kind = PresetKind.MCP,
            name = "GitHub",
            description = "d",
            transport = "streamable_http",
            url = "https://api.githubcopilot.com/mcp/",
            legacyUrls = listOf("https://api.githubcopilot.com/mcp/"),
            version = 2,
            auth = PresetAuth.PAT,
            authHeader = "Authorization",
            authPrefix = "Bearer ",
        )
        val server = legacyServer(
            item.id,
            "https://api.githubcopilot.com/mcp/",
            oauth = McpOAuthState(enabled = true, clientId = null),
        )
        val migrated = upgradePresetServer(server, item)

        assertNull(migrated.commonOptions.oauth)
        assertEquals(McpPresetAuth.MODE_PAT, migrated.commonOptions.presetAuth?.mode)
        assertTrue(migrated.missingCredential)
    }

    @Test
    fun `migration is idempotent once preset auth exists`() {
        val item = promotedPreset()
        val once = upgradePresetServer(legacyServer(item.id, "https://mcp.firecrawl.dev/mcp"), item)
        val twice = upgradePresetServer(once, item)
        assertEquals(once, twice)
    }

    @Test
    fun `user customized server is not upgraded by plan`() {
        val item = promotedPreset()
        val server = legacyServer(item.id, "https://mcp.firecrawl.dev/mcp")
        val state = PresetExtensionState(
            id = item.id,
            installedVersion = 1,
            serverId = server.id.toString(),
            userModified = true,
        )
        val plan = computeInstallPlan(
            PresetCatalog(version = 1, items = listOf(item)),
            Settings(mcpServers = listOf(server), presetExtensions = listOf(state)),
            emptySet(),
        )
        assertTrue(plan.mcpUpgrades.isEmpty())
    }

    @Test
    fun `removed preset server is not resurrected by upgrade or reinstall plan`() {
        val item = promotedPreset()
        val server = legacyServer(item.id, "https://mcp.firecrawl.dev/mcp")
        val state = PresetExtensionState(
            id = item.id,
            installedVersion = 1,
            serverId = server.id.toString(),
            removed = true,
        )
        val plan = computeInstallPlan(
            PresetCatalog(version = 1, items = listOf(item)),
            Settings(mcpServers = listOf(server), presetExtensions = listOf(state)),
            emptySet(),
        )

        // 删过的项：既不补装也不升级，状态里的 removed 保留，不会被重置成启用。
        assertTrue(plan.mcpToAdd.isEmpty())
        assertTrue(plan.mcpUpgrades.isEmpty())
        val next = plan.nextStates.single()
        assertTrue(next.removed)
        assertEquals(server.id.toString(), next.serverId)
    }
}
