package me.rerere.ai.provider.providers.google

import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import kotlinx.serialization.json.JsonObject

/**
 * Gemini 3/4 用 thinkingLevel，2.5 用 thinkingBudget。
 * 这里钉住每个档位的映射，尤其是 XHIGH 不能被悄悄降成 high。
 */
class GoogleThinkingConfigTest {

    private fun model(id: String) = Model(
        modelId = id,
        displayName = id,
        abilities = listOf(ModelAbility.REASONING),
    )

    private fun levelOf(config: JsonObject): String? =
        config["thinkingLevel"]?.jsonPrimitive?.content

    private fun budgetOf(config: JsonObject): Int? =
        config["thinkingBudget"]?.jsonPrimitive?.content?.toIntOrNull()

    @Test
    fun `gemini 3 maps every level and keeps xhigh distinct`() {
        val gemini3 = model("gemini-3-pro-preview")
        assertEquals("minimal", levelOf(buildThinkingConfig(gemini3, ReasoningLevel.OFF)))
        assertEquals("low", levelOf(buildThinkingConfig(gemini3, ReasoningLevel.LOW)))
        assertEquals("medium", levelOf(buildThinkingConfig(gemini3, ReasoningLevel.MEDIUM)))
        assertEquals("high", levelOf(buildThinkingConfig(gemini3, ReasoningLevel.HIGH)))
        assertEquals("xhigh", levelOf(buildThinkingConfig(gemini3, ReasoningLevel.XHIGH)))
        assertEquals("xhigh", levelOf(buildThinkingConfig(gemini3, ReasoningLevel.MAX)))
        // AUTO 不写参数，交给服务端决定
        val auto = buildThinkingConfig(gemini3, ReasoningLevel.AUTO)
        assertFalse(auto.containsKey("thinkingLevel"))
        assertFalse(auto.containsKey("thinkingBudget"))
    }

    @Test
    fun `gemini 3 never sends budget because the API rejects it`() {
        val gemini3 = model("gemini-4-flash")
        for (level in ReasoningLevel.entries) {
            val config = buildThinkingConfig(gemini3, level)
            assertFalse("$level 不应带 thinkingBudget", config.containsKey("thinkingBudget"))
        }
    }

    @Test
    fun `gemini 2_5 uses budget and turns thoughts off when disabled`() {
        val pro = model("gemini-2.5-pro")
        assertEquals(8_000, budgetOf(buildThinkingConfig(pro, ReasoningLevel.HIGH)))
        assertEquals(16_000, budgetOf(buildThinkingConfig(pro, ReasoningLevel.XHIGH)))

        // OFF 对 2.5-pro 不写 0：pro 不吃 0 预算，保持服务端默认
        val proOff = buildThinkingConfig(pro, ReasoningLevel.OFF)
        assertFalse(proOff.containsKey("thinkingBudget"))

        val flash = model("gemini-2.5-flash")
        val flashOff = buildThinkingConfig(flash, ReasoningLevel.OFF)
        assertEquals(0, budgetOf(flashOff))
        assertEquals("false", flashOff["includeThoughts"]?.jsonPrimitive?.content)
    }
}
