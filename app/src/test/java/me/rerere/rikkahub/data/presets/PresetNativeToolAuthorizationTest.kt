package me.rerere.rikkahub.data.presets

import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 内置工具（循序思考）必须按助手授权，不能被预制开关或首次同步写进所有助手。
 *
 * 这是 2.1.0 的真实缺陷之一：用户从没在某个助手里开过循序思考，模型却收到了这个工具，
 * 既是「未经授权改了模型可见的工具面」，也让每个助手的工具清单不可预测。
 */
class PresetNativeToolAuthorizationTest {

    private val preset = PresetDefinition(
        id = "mcp.sequential-thinking",
        kind = PresetKind.MCP,
        name = "循序思考",
        description = "内置工具",
        transport = "native",
        available = true,
        coveredByNative = "sequential_thinking",
    )

    private fun assistant(name: String, tools: List<LocalToolOption> = emptyList()) =
        Assistant(name = name, localTools = tools)

    @Test
    fun `enabling the preset does not touch any assistant tool list`() {
        val before = Settings(assistants = listOf(assistant("A"), assistant("B")))

        val after = applyNativePresetState(before, preset, enabled = true)

        assertEquals(before.assistants, after.assistants)
        assertTrue(after.presetExtensions.stateOf(preset.id).nativeApplied)
    }

    @Test
    fun `disabling the preset keeps the assistant level opt in`() {
        val optedIn = assistant("A", listOf(LocalToolOption.SequentialThinking))
        val before = Settings(assistants = listOf(optedIn, assistant("B")))

        val after = applyNativePresetState(before, preset, enabled = false)

        // 关掉预制项不等于替用户从助手里删工具；要关就在那个助手的本机工具里关。
        assertEquals(before.assistants, after.assistants)
        assertTrue(LocalToolOption.SequentialThinking in after.assistants.first().localTools)
    }

    @Test
    fun `non native presets are left alone`() {
        val before = Settings(assistants = listOf(assistant("A")))
        val mcp = preset.copy(id = "mcp.exa", transport = "streamable_http", coveredByNative = null)

        val after = applyNativePresetState(before, mcp, enabled = true)

        assertEquals(before, after)
        assertFalse(after.presetExtensions.stateOf(mcp.id).nativeApplied)
    }
}
