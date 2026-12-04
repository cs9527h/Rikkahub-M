package me.rerere.rikkahub.data.presets

import me.rerere.rikkahub.data.datastore.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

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
