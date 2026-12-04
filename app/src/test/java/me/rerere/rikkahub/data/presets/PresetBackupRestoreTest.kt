package me.rerere.rikkahub.data.presets

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.rerere.rikkahub.data.ai.mcp.McpCommonOptions
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.sync.BackupManager
import me.rerere.rikkahub.data.datastore.migration.SettingsJsonMigrator
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * 预制扩展状态的备份/恢复契约（E 组要求：备份保留删除状态和自定义配置）。
 *
 * 备份走的是「Settings 整体序列化 → portableSettings 去掉凭据 → settings.json」，
 * 恢复反过来走「^SettingsJsonMigrator → decodeFromString<Settings>」。这里不模拟整条 zip 流程，
 * 只锁这条链上**唯一会丢字段**的两个环节：portableSettings 的键过滤、以及迁移后的反序列化。
 */
class PresetBackupRestoreTest {

    private val states = listOf(
        PresetExtensionState(
            id = "mcp.context7",
            removed = true,
            installedVersion = 3,
            serverId = Uuid.random().toString(),
            updatedAt = 1_700_000_000_000L,
        ),
        PresetExtensionState(id = "skill.weread", disabled = true, installedVersion = 2),
        PresetExtensionState(
            id = "mcp.exa",
            userModified = true,
            installedVersion = 1,
            serverId = Uuid.random().toString(),
        ),
    )

    private fun settings(): Settings = Settings().copy(presetExtensions = states)

    private fun encodePortable(settings: Settings, includeCredentials: Boolean = false): String {
        val root = JsonInstant.parseToJsonElement(JsonInstant.encodeToString(settings)).jsonObject
        return BackupManager.portableSettings(root, includeCredentials).toString()
    }

    @Test
    fun `backup and restore keep removed disabled and user modified states`() {
        val encoded = encodePortable(settings())
        val restored = JsonInstant.decodeFromString<Settings>(SettingsJsonMigrator.migrate(encoded))

        assertEquals("恢复后预制状态条数必须一致", states.size, restored.presetExtensions.size)
        val byId = restored.presetExtensions.associateBy { it.id }
        assertTrue("删除状态必须随备份走，否则换机会复活", byId.getValue("mcp.context7").removed)
        assertTrue("禁用状态必须随备份走", byId.getValue("skill.weread").disabled)
        assertTrue("用户改过的标记必须随备份走，恢复后不能被升级覆盖", byId.getValue("mcp.exa").userModified)
        assertEquals(3, byId.getValue("mcp.context7").installedVersion)
        assertEquals(
            "MCP server id 必须稳定，恢复后要能对上原来的服务器",
            states.first().serverId,
            byId.getValue("mcp.context7").serverId,
        )
    }

    @Test
    fun `backup with credentials also keeps preset states`() {
        val restored = JsonInstant.decodeFromString<Settings>(
            SettingsJsonMigrator.migrate(encodePortable(settings(), includeCredentials = true)),
        )
        assertEquals(states.size, restored.presetExtensions.size)
        assertTrue(restored.presetExtensions.any { it.removed })
    }

    @Test
    fun `preset states survive the credential stripping`() {
        val portable = JsonObject(JsonInstant.parseToJsonElement(encodePortable(settings())).jsonObject)
        // portableSettings 会按字段名剔除凭据；预制状态既不是凭据也不叫 apiKey/headers，
        // 不能被误删，否则「删过的预制项」在恢复后会自己回来。
        assertTrue("settings.json 里必须保留 presetExtensions", "presetExtensions" in portable)
    }

    @Test
    fun `weread api key is stripped from the default backup`() {
        val withKey = Settings().copy(presetExtensions = states, wereadApiKey = "wrk-secret-123")
        val portable = encodePortable(withKey)
        assertFalse("不含凭据的备份不能写进微信读书 Key", portable.contains("wrk-secret-123"))
        val restored = JsonInstant.decodeFromString<Settings>(SettingsJsonMigrator.migrate(portable))
        assertEquals("Key 被剔除后应回到空串，恢复出来不能是脏值", "", restored.wereadApiKey)
        // 只有用户显式选择「携带凭据」时才保留。
        assertTrue(encodePortable(withKey, includeCredentials = true).contains("wrk-secret-123"))
    }

    @Test
    fun `mcp headers and oauth tokens are stripped from the default backup`() {
        val serverId = Uuid.random()
        val server = McpServerConfig.StreamableHTTPServer(
            id = serverId,
            commonOptions = McpCommonOptions(
                enable = true,
                name = "preset-server",
                headers = listOf("Authorization" to "Bearer SECRET-header"),
            ),
            url = "https://example.com/mcp",
        )
        val withServer = Settings().copy(mcpServers = listOf(server))

        val portable = encodePortable(withServer)
        assertFalse("MCP 自定义 header 里的凭据不能进不含凭据的备份", portable.contains("SECRET-header"))
        assertFalse("连 header 名都不该留（会暴露鉴权方式）", portable.contains("Authorization"))
        assertTrue("服务器本身要保留，否则恢复后用户配置全丢", portable.contains(serverId.toString()))

        // 只有用户显式选择「携带凭据」时才保留
        assertTrue(encodePortable(withServer, includeCredentials = true).contains("SECRET-header"))
    }

    @Test
    fun `preset extension state carries no credential fields`() {
        val withKey = Settings().copy(presetExtensions = states, wereadApiKey = "wrk-secret-123")
        val portable = encodePortable(withKey)
        assertFalse("预制状态里不能出现凭据", portable.contains("wrk-secret-123"))
        // 诊断计数（feature_use / markdown_render）只在内存聚合器里，不属于 Settings，备份里不该出现
        assertFalse("备份不能包含诊断计数", portable.contains("feature_use_count"))
        assertFalse("备份不能包含诊断计数", portable.contains("markdown_render_ms"))
        assertFalse("备份不能包含诊断聚合", portable.contains("rm-diag"))
    }

    @Test
    fun `old backup without preset extensions still restores`() {
        // 2.0 及更早的备份没有 presetExtensions：反序列化必须走默认空列表，不能整份恢复失败。
        val legacy = """{"init":false,"assistants":[],"mcpServers":[]}"""
        val restored = JsonInstant.decodeFromString<Settings>(SettingsJsonMigrator.migrate(legacy))
        assertTrue("旧备份必须能恢复", restored.presetExtensions.isEmpty())
        assertFalse("默认不能把预制项当成已删除", restored.presetExtensions.any { it.removed })
    }
}
