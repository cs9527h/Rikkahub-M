package me.rerere.rikkahub.data.repository

import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.model.MessageNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageNodeWritePlanTest {
    private fun node(id: String, text: String) = MessageNode(
        id = kotlin.uuid.Uuid.parse(id),
        messages = listOf(UIMessage.user(text)),
    )

    private val a = node("00000000-0000-4000-8000-000000000001", "a")
    private val b = node("00000000-0000-4000-8000-000000000002", "b")
    private val c = node("00000000-0000-4000-8000-000000000003", "c")

    @Test
    fun `appending only inserts from old size`() {
        val plan = planMessageNodeWrite(listOf(a, b), listOf(a, b, c)) as MessageNodeWritePlan.Tail
        assertEquals(null, plan.updateFrom)
        assertEquals(2, plan.appendFrom)
    }

    @Test
    fun `changing the tail updates only the changed suffix`() {
        val changed = b.copy(messages = listOf(UIMessage.user("b2")))
        val plan = planMessageNodeWrite(listOf(a, b), listOf(a, changed)) as MessageNodeWritePlan.Tail
        assertEquals(1, plan.updateFrom)
        assertEquals(2, plan.appendFrom)
    }

    @Test
    fun `unchanged history writes no message nodes`() {
        val plan = planMessageNodeWrite(listOf(a, b), listOf(a, b)) as MessageNodeWritePlan.Tail
        assertEquals(null, plan.updateFrom)
        assertEquals(2, plan.appendFrom)
    }

    @Test
    fun `deletion and reorder fall back to replace all`() {
        assertTrue(planMessageNodeWrite(listOf(a, b, c), listOf(a, c)) is MessageNodeWritePlan.ReplaceAll)
        assertTrue(planMessageNodeWrite(listOf(a, b), listOf(b, a)) is MessageNodeWritePlan.ReplaceAll)
        assertTrue(planMessageNodeWrite(emptyList(), listOf(a)) is MessageNodeWritePlan.ReplaceAll)
    }
}
