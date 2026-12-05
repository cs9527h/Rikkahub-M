package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SequentialThinkingToolTest {
    @Before
    fun setUp() {
        SequentialThinkingStore.reset()
    }

    private fun textOf(parts: List<UIMessagePart>): String =
        (parts.first() as UIMessagePart.Text).text

    @Test
    fun `records thoughts and reports progress without any runtime dependency`() {
        val tool = buildSequentialThinkingTool()
        assertEquals("sequential_thinking", tool.name)

        val result = Json.parseToJsonElement(
            runBlocking {
                textOf(
                    tool.execute(
                        Json.parseToJsonElement(
                            """{"thought":"first","thoughtNumber":1,"totalThoughts":3,"nextThoughtNeeded":true}"""
                        )
                    )
                )
            }
        ).jsonObject

        assertEquals(1, result["thoughtNumber"]!!.jsonPrimitive.content.toInt())
        assertEquals(3, result["totalThoughts"]!!.jsonPrimitive.content.toInt())
        assertTrue(result["nextThoughtNeeded"]!!.jsonPrimitive.boolean)
        assertEquals("main", result["branchId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `revision keeps one entry per thought number`() {
        val tool = buildSequentialThinkingTool()
        runBlocking {
            tool.execute(
                Json.parseToJsonElement(
                    """{"thought":"v1","thoughtNumber":1,"totalThoughts":2,"nextThoughtNeeded":true}"""
                )
            )
            val revised = tool.execute(
                Json.parseToJsonElement(
                    """{"thought":"v2","thoughtNumber":1,"totalThoughts":2,"nextThoughtNeeded":false,"isRevision":true,"revisesThought":1}"""
                )
            )
            val text = textOf(revised)
            val recorded = Json.parseToJsonElement(text)
                .jsonObject["recordedThoughts"]!!.jsonPrimitive.content.toInt()
            assertEquals(1, recorded)
        }
    }
}
