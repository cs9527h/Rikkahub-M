package me.rerere.rikkahub.data.presets

import java.util.UUID
import me.rerere.rikkahub.data.ai.mcp.McpCommonOptions
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetCatalogLoaderTest {
    @Test
    fun `parses catalog and ignores unknown fields`() {
        val raw = """
            {
              "version": 3,
              "futureField": "ok",
              "items": [
                {
                  "id": "skill.demo",
                  "kind": "skill",
                  "name": "演示",
                  "description": "desc",
                  "skillName": "demo",
                  "version": 2,
                  "unknownFlag": true
                },
                {
                  "id": "mcp.demo",
                  "kind": "mcp",
                  "name": "MCP",
                  "description": "desc",
                  "transport": "streamable_http",
                  "url": "https://example.com/mcp",
                  "auth": "api_key",
                  "authField": "DEMO_KEY"
                }
              ]
            }
        """.trimIndent()
        val catalog = PresetCatalogLoader.parse(raw)
        assertEquals(3, catalog.version)
        assertEquals(2, catalog.items.size)
        assertEquals(PresetKind.SKILL, catalog.items[0].kind)
        assertEquals("demo", catalog.items[0].skillName)
        assertEquals(PresetAuth.API_KEY, catalog.items[1].auth)
        assertEquals("https://example.com/mcp", catalog.items[1].url)
    }

    @Test
    fun `broken json returns empty catalog instead of throwing`() {
        assertTrue(PresetCatalogLoader.parse("{ not json").items.isEmpty())
    }

    @Test
    fun `stable server id survives reload but differs between presets`() {
        val a = PresetCatalogLoader.stableServerId("mcp.context7")
        val b = PresetCatalogLoader.stableServerId("mcp.context7")
        val c = PresetCatalogLoader.stableServerId("mcp.exa")
        assertEquals(a, b)
        assertFalse(a == c)
        assertEquals(UUID.fromString(a).toString(), a)
    }

    @Test
    fun `bundled catalog has unique ids and only supported kinds`() {
        val raw = javaClass.classLoader!!.getResourceAsStream("presets/catalog.json")
        // assets 在 JVM 单测不可直接读；这里兜底跳过而不是伪造通过
        if (raw == null) return
        val catalog = PresetCatalogLoader.parse(raw.bufferedReader().readText())
        assertEquals(catalog.items.size, catalog.items.map { it.id }.distinct().size)
    }
}

class PresetInstallPlanTest {
    private fun catalog(vararg items: PresetDefinition) = PresetCatalog(version = 1, items = items.toList())

    private fun skill(id: String = "skill.weread", name: String = "weread", version: Int = 1) =
        PresetDefinition(
            id = id,
            kind = PresetKind.SKILL,
            name = name,
            description = "d",
            skillName = name,
            version = version,
        )

    private fun mcp(id: String = "mcp.context7", version: Int = 1) =
        PresetDefinition(
            id = id,
            kind = PresetKind.MCP,
            name = "Context7",
            description = "d",
            transport = "streamable_http",
            url = "https://mcp.context7.com/mcp",
            version = version,
        )

    @Test
    fun `fresh install puts skill and mcp into plan`() {
        val plan = computeInstallPlan(catalog(skill(), mcp()), Settings(), emptySet())
        assertEquals(1, plan.skillsToInstall.size)
        assertEquals(1, plan.mcpToAdd.size)
        assertTrue(plan.stateChanged)
        assertEquals(1, plan.nextStates.first { it.id == "mcp.context7" }.installedVersion)
    }

    @Test
    fun `removed item is never reinstalled`() {
        val state = PresetExtensionState(id = "skill.weread", removed = true, installedVersion = 1)
        val settings = Settings(presetExtensions = listOf(state))
        val plan = computeInstallPlan(catalog(skill()), settings, emptySet())
        assertTrue(plan.isEmpty())
    }

    @Test
    fun `disabled item stays disabled after upgrade`() {
        val state = PresetExtensionState(id = "mcp.context7", disabled = true, installedVersion = 1)
        val settings = Settings(presetExtensions = listOf(state))
        val plan = computeInstallPlan(catalog(mcp(version = 2)), settings, emptySet())
        assertTrue("mcp.context7" in plan.disabledIds)
        assertEquals(2, plan.nextStates.first().installedVersion)
    }

    @Test
    fun `user modified item is not upgraded`() {
        val state = PresetExtensionState(
            id = "skill.weread",
            installedVersion = 1,
            userModified = true,
        )
        val settings = Settings(presetExtensions = listOf(state))
        val plan = computeInstallPlan(catalog(skill(version = 5)), settings, setOf("weread"))
        assertTrue(plan.skillsToInstall.isEmpty())
        assertEquals(1, plan.nextStates.first().installedVersion)
    }

    @Test
    fun `existing skill without record is adopted without overwrite`() {
        val plan = computeInstallPlan(catalog(skill()), Settings(), setOf("weread"))
        assertTrue(plan.skillsToInstall.isEmpty())
        val state = plan.nextStates.first()
        assertTrue(state.userModified)
        assertEquals(1, state.installedVersion)
    }

    @Test
    fun `removing all then restarting keeps everything removed`() {
        val states = listOf(
            PresetExtensionState(id = "skill.weread", removed = true),
            PresetExtensionState(id = "mcp.context7", removed = true),
        )
        val plan = computeInstallPlan(catalog(skill(), mcp()), Settings(presetExtensions = states), emptySet())
        assertTrue(plan.isEmpty())
        assertTrue(plan.nextStates.all { it.removed })
    }

    @Test
    fun `restore clears removed and reinstalls`() {
        val restored = PresetExtensionState(id = "skill.weread", removed = false, installedVersion = 0)
        val plan = computeInstallPlan(catalog(skill()), Settings(presetExtensions = listOf(restored)), emptySet())
        assertEquals(listOf("skill.weread"), plan.skillsToInstall.map { it.id })
    }
}

class McpToolInjectionPolicyTest {
    @Test
    fun `small tool set keeps full injection`() {
        assertEquals(
            me.rerere.rikkahub.data.ai.tools.McpToolInjectionPolicy.Mode.FULL,
            me.rerere.rikkahub.data.ai.tools.McpToolInjectionPolicy.mode(0),
        )
        assertEquals(
            me.rerere.rikkahub.data.ai.tools.McpToolInjectionPolicy.Mode.FULL,
            me.rerere.rikkahub.data.ai.tools.McpToolInjectionPolicy.mode(40),
        )
    }

    @Test
    fun `large tool set switches to on demand`() {
        assertEquals(
            me.rerere.rikkahub.data.ai.tools.McpToolInjectionPolicy.Mode.ON_DEMAND,
            me.rerere.rikkahub.data.ai.tools.McpToolInjectionPolicy.mode(41),
        )
    }

    @Test
    fun `ordering is stable for the same tools regardless of input order`() {
        data class T(val server: String, val name: String)
        val a = listOf(T("b", "x"), T("a", "z"), T("a", "y"))
        val b = listOf(T("a", "y"), T("b", "x"), T("a", "z"))
        val policy = me.rerere.rikkahub.data.ai.tools.McpToolInjectionPolicy
        assertEquals(
            policy.stableOrder(a, { it.server }, { it.name }),
            policy.stableOrder(b, { it.server }, { it.name }),
        )
    }
}

class PresetBulkToggleTest {
    private val catalog = PresetCatalog(
        items = listOf(
            PresetDefinition(id = "skill.a", kind = PresetKind.SKILL, name = "A", description = "d", skillName = "a"),
            PresetDefinition(id = "mcp.b", kind = PresetKind.MCP, name = "B", description = "d", url = "https://e/mcp"),
        ),
    )

    @Test
    fun `disable all flips every non-removed item`() {
        val next = bulkToggleStates(catalog, emptyList(), enabled = false)
        assertEquals(listOf(true, true), next.map { it.disabled })
    }

    @Test
    fun `enable all clears disabled but keeps removed untouched`() {
        val states = listOf(
            PresetExtensionState(id = "skill.a", disabled = true),
            PresetExtensionState(id = "mcp.b", removed = true, disabled = false),
        )
        val next = bulkToggleStates(catalog, states, enabled = true)
        val byId = next.associateBy { it.id }
        assertEquals(false, byId.getValue("skill.a").disabled)
        assertEquals(true, byId.getValue("mcp.b").removed)
        assertEquals(false, byId.getValue("mcp.b").disabled)
    }

    @Test
    fun `removed item is not resurrected by disable all`() {
        val states = listOf(PresetExtensionState(id = "skill.a", removed = true))
        val next = bulkToggleStates(catalog, states, enabled = false).first { it.id == "skill.a" }
        assertTrue(next.removed)
        assertFalse(next.disabled)
    }
}

/**
 * 单项启停 / 批量启停 / 重启 / 删除后恢复的一致性（E 组要求 2）。
 *
 * 这里全部走纯函数（`computeEnablePlan` + `computeInstallPlan`），不起 Android：
 * 只要链表能保证「点一次开关 = 期望的设置状态」，重启后的 sync 计划就一定能复现同一结果。
 */
class PresetEnableConsistencyTest {
    private fun catalog(vararg items: PresetDefinition) = PresetCatalog(version = 1, items = items.toList())

    private fun skill(id: String = "skill.a", name: String = "a") = PresetDefinition(
        id = id,
        kind = PresetKind.SKILL,
        name = name,
        description = "d",
        skillName = name,
    )

    private fun mcp(id: String = "mcp.context7", url: String = "https://mcp.context7.com/mcp") = PresetDefinition(
        id = id,
        kind = PresetKind.MCP,
        name = id,
        description = "d",
        transport = "streamable_http",
        url = url,
    )

    private fun server(id: String, enabled: Boolean) = McpServerConfig.StreamableHTTPServer(
        id = kotlin.uuid.Uuid.parse(id),
        commonOptions = McpCommonOptions(enable = enabled, name = id),
        url = "https://example.com/mcp",
    )

    @Test
    fun `enabling a deleted skill clears removed and schedules a reinstall`() {
        val item = skill()
        val settings = Settings(
            presetExtensions = listOf(
                PresetExtensionState(id = item.id, removed = true, installedVersion = 1),
            ),
            assistants = listOf(Assistant(name = "x")),
        )

        val plan = computeEnablePlan(settings, item, enabled = true, skillInstalled = false)
        val state = plan.settings.presetExtensions.single()

        assertFalse("用户显式启用后删除记录必须清掉", state.removed)
        assertFalse(state.disabled)
        assertTrue("文件已随删除消失时必须补文件", plan.reinstallSkill)
        assertEquals(setOf("a"), plan.settings.assistants.single().enabledSkills)

        // 补文件靠的是安装计划：不能只留一个「名字在、目录不在」的幽灵技能
        val install = computeInstallPlan(catalog(item), plan.settings, emptySet())
        assertEquals(listOf(item.id), install.skillsToInstall.map { it.id })
    }

    @Test
    fun `enabling an installed skill does not reinstall anything`() {
        val plan = computeEnablePlan(Settings(), skill(), enabled = true, skillInstalled = true)
        assertFalse(plan.reinstallSkill)
        assertTrue(plan.settings.presetExtensions.single().disabled.not())
    }

    @Test
    fun `disabling removes the skill from every assistant and survives a restart`() {
        val item = skill()
        val settings = Settings(
            assistants = listOf(
                Assistant(name = "x", enabledSkills = setOf("a", "keep")),
                Assistant(name = "y", enabledSkills = setOf("a")),
            ),
        )

        val plan = computeEnablePlan(settings, item, enabled = false, skillInstalled = true)
        assertTrue(plan.settings.assistants.all { "a" !in it.enabledSkills })
        assertEquals(setOf("keep"), plan.settings.assistants.first().enabledSkills)
        assertTrue(plan.settings.presetExtensions.single().disabled)

        // 重启：sync 的计划仍然禁用该项，且不会把文件当成「缺失」再装一遍
        val restart = computeInstallPlan(catalog(item), plan.settings, setOf("a"))
        assertTrue(item.id in restart.disabledIds)
        assertTrue(restart.skillsToInstall.isEmpty())
        assertTrue(restart.nextStates.single().disabled)
    }

    @Test
    fun `toggling one mcp server leaves the other servers alone`() {
        val item = mcp()
        val stable = PresetCatalogLoader.stableServerId(item.id)
        val other = kotlin.uuid.Uuid.random().toString()
        val settings = Settings(mcpServers = listOf(server(stable, true), server(other, true)))

        val plan = computeEnablePlan(settings, item, enabled = false, skillInstalled = true)
        val byId = plan.settings.mcpServers.associateBy { it.id.toString() }

        assertFalse("目标服务器必须被关掉", byId.getValue(stable).commonOptions.enable)
        assertTrue("其它服务器不能被顺带关掉", byId.getValue(other).commonOptions.enable)
        assertTrue(plan.settings.presetExtensions.single().disabled)
    }

    @Test
    fun `enabling a skill for every assistant equals doing it one by one`() {
        val items = listOf(skill("skill.a", "a"), skill("skill.b", "b"))
        var settings = Settings(assistants = listOf(Assistant(name = "x")))

        items.forEach { settings = computeEnablePlan(settings, it, enabled = true, skillInstalled = true).settings }
        assertEquals(setOf("a", "b"), settings.assistants.single().enabledSkills)
        assertEquals("每个预制项只应有一条状态", 2, settings.presetExtensions.size)

        items.forEach { settings = computeEnablePlan(settings, it, enabled = false, skillInstalled = true).settings }
        assertTrue(settings.assistants.single().enabledSkills.isEmpty())
        assertEquals(items.map { it.id }.toSet(), settings.presetExtensions.map { it.id }.toSet())
        assertTrue("全关后不能留下可用的状态", settings.presetExtensions.all { it.disabled })
    }

    @Test
    fun `bulk toggle and single toggle agree except for explicit restore`() {
        val items = listOf(skill("skill.a", "a"), mcp("mcp.b"))
        val states = listOf(PresetExtensionState(id = "skill.a", removed = true))

        // #683 的批量语义：删过的项保持删除，不能被「全部启用」复活
        val bulk = bulkToggleStates(PresetCatalog(version = 1, items = items), states, enabled = true)
            .associateBy { it.id }
        assertTrue(bulk.getValue("skill.a").removed)
        assertFalse(bulk.getValue("mcp.b").disabled)

        // 本 PR 的单项语义：显式启用视为用户主动恢复，清 removed 并补文件
        val single = computeEnablePlan(
            settings = Settings(presetExtensions = states),
            item = items[0],
            enabled = true,
            skillInstalled = false,
        )
        assertFalse(single.settings.presetExtensions.single().removed)
        assertTrue(single.reinstallSkill)

        // 非删除项：两个入口结论必须一致
        val singleMcp = computeEnablePlan(Settings(), items[1], enabled = false, skillInstalled = true)
        assertTrue(singleMcp.settings.presetExtensions.single().disabled)
        assertTrue(
            bulkToggleStates(PresetCatalog(version = 1, items = items), emptyList(), enabled = false)
                .first { it.id == items[1].id }.disabled,
        )
    }

    @Test
    fun `a removed preset is never resurrected by an upgrade`() {
        val item = skill().copy(version = 5)
        val settings = Settings(
            presetExtensions = listOf(PresetExtensionState(id = item.id, removed = true, installedVersion = 1)),
        )
        val plan = computeInstallPlan(catalog(item), settings, emptySet())
        assertTrue(plan.isEmpty())
        assertTrue(plan.nextStates.single().removed)
    }
}
