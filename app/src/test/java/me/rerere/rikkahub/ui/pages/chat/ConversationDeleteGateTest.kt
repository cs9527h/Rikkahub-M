package me.rerere.rikkahub.ui.pages.chat

import kotlin.uuid.Uuid
import me.rerere.rikkahub.data.model.Conversation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * RM-014：抽屉删除整段对话必须先确认，未确认不产生删除。
 *
 * 对应 #514 的缺口：那次只改了 `ChatDrawer.kt`，没有留下「点删除不等于删除」的用例。
 */
class ConversationDeleteGateTest {
    private fun conversation(title: String) = Conversation(
        assistantId = Uuid.random(),
        title = title,
        messageNodes = emptyList(),
    )

    @Test
    fun `request only stages the conversation`() {
        val gate = ConversationDeleteGate()
        val target = conversation("待删除")

        gate.request(target)

        assertSame(target, gate.pending)
        // 只登记不会返回可删除项：确认才取。
        assertEquals(1, listOfNotNull(gate.pending).size)
    }

    @Test
    fun `confirm returns the staged conversation once and clears`() {
        val gate = ConversationDeleteGate()
        val target = conversation("待删除")

        gate.request(target)
        val confirmed = gate.takeConfirmed()

        assertSame(target, confirmed)
        assertNull(gate.pending)
        assertNull("重复确认不能再次删除同一条会话", gate.takeConfirmed())
    }

    @Test
    fun `dismiss clears without yielding a target`() {
        val gate = ConversationDeleteGate()
        gate.request(conversation("待删除"))

        gate.dismiss()

        assertNull(gate.pending)
        assertNull(gate.takeConfirmed())
    }

    @Test
    fun `confirm without request is a no-op`() {
        val gate = ConversationDeleteGate()

        assertNull(gate.takeConfirmed())
    }
}
