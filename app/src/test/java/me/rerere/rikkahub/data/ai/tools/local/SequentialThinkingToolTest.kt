package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SequentialThinkingToolTest {
    @Before
    fun setUp() {
        SequentialThinkingStore.reset()
    }

    @Test
    fun `records thoughts and reports progress without any runtime dependency`() {
        val tool = buildSequentialThinkingTool()
        assertEquals("sequential_thinking", tool.name)

        val result = Json.parseToJsonElement(
            kotlinx.coroutines.runBlocking {
                tool.execute(
                    Json.parseToJsonElement(
                        """
                        {"thought":"first","thoughtNumber":1,"totalThoughts":3,"nextThoughtNeeded":true}
                        """.trimIndent()
                    ).jsonObject
                ).first().let { (it as me.rerere.ai.ui.UIMessagePart.Text).text }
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
        kotlinx.coroutines.runBlocking {
            tool.execute(
                Json.parseToJsonElement(
                    """{"thought":"v1","thoughtNumber":1,"totalThoughts":2,"nextThoughtNeeded":true}"""
                ).jsonObject
            )
            val revised = tool.execute(
                Json.parseToJsonElement(
                    """{"thought":"v2","thoughtNumber":1,"totalThoughts":2,"nextThoughtNeeded":false,"isRevision":true,"revisesThought":1}"""
                ).jsonObject
            )
            val text = (revised.first() as me.rerere.ai.ui.UIMessagePart.Text).text
            val recorded = Json.parseToJsonElement(text).jsonObject["recordedThoughts"]!!.jsonPrimitive.content.toInt()
            assertEquals(1, recorded)
        }
    }
}
