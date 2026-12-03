package me.rerere.rikkahub.service

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.data.model.toMessageNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * RM-017：失败后从断点继续，已执行完的工具不能再次执行。
 *
 * 这里只测「从哪继续」的判定；AgentLoop 看到 isExecuted 会跳过执行，由 ai 模块的循环测试覆盖。
 */
class FailedStepResumeTest {

    private fun tool(
        id: String,
        executed: Boolean = true,
        approval: ToolApprovalState = ToolApprovalState.Auto,
    ) = UIMessagePart.Tool(
        toolCallId = id,
        toolName = "search",
        input = """{"q":"x"}""",
        output = if (executed) listOf(UIMessagePart.Text("result")) else emptyList(),
        approvalState = approval,
    )

    private fun assistant(vararg parts: UIMessagePart) = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = parts.toList(),
        interrupted = true,
    )

    @Test
    fun `normally finished message is not offered as a failed step`() {
        val message = assistant(tool("call-1"), UIMessagePart.Text("done"))
            .copy(interrupted = false)
        assertNull(message.planFailedStepResume())
    }

    @Test
    fun `message without tools cannot resume locally`() {
        assertNull(assistant(UIMessagePart.Text("hello")).planFailedStepResume())
    }

    @Test
    fun `trailing half step is dropped so the model redoes only that step`() {
        val message = assistant(
            UIMessagePart.Text("我先查一下"),
            tool("call-1"),
            UIMessagePart.Text("根据查询结果，"),
        )

        val plan = message.planFailedStepResume()

        assertEquals(2, plan!!.parts.size)
        assertEquals(1, plan.reusedToolCalls)
        assertEquals(1, plan.droppedParts)
        assertTrue(plan.parts.last() is UIMessagePart.Tool)
    }

    @Test
    fun `message already ending at a tool result resumes without truncation`() {
        val message = assistant(
            UIMessagePart.Text("查一下"),
            tool("call-1"),
            tool("call-2"),
        )

        val plan = message.planFailedStepResume()

        assertEquals(message.parts, plan!!.parts)
        assertEquals(2, plan.reusedToolCalls)
        assertEquals(0, plan.droppedParts)
    }

    @Test
    fun `unexecuted tool means unknown side effect and must not be replayed`() {
        val message = assistant(
            tool("call-1"),
            tool("call-2", executed = false),
            UIMessagePart.Text("半截回复"),
        )

        assertNull(message.planFailedStepResume())
        assertFalse(message.canResumeFailedStep())
    }

    @Test
    fun `pending approval is not treated as a failed step`() {
        val message = assistant(
            tool("call-1", executed = false, approval = ToolApprovalState.Pending),
        )

        assertFalse(message.canResumeFailedStep())
    }

    @Test
    fun `user message is never resumed as an assistant turn`() {
        val message = UIMessage(
            role = MessageRole.USER,
            parts = listOf(tool("call-1")),
            interrupted = true,
        )

        assertNull(message.planFailedStepResume())
    }

    @Test
    fun `stale candidate cannot truncate the selected variant or regenerate it`() {
        val stale = assistant(tool("stale"), UIMessagePart.Text("old partial"))
        val selected = assistant(tool("selected"), UIMessagePart.Text("new partial"))
        val tail = MessageNode(messages = listOf(stale, selected), selectIndex = 1)
        val current = Conversation.ofId(Uuid.random(), messages = listOf(tail))

        assertNull(current.resumeFailedStep(stale.id))
        assertSame(selected, current.currentMessages.single())
    }

    @Test
    fun `advanced conversation rejects resume of a previously eligible reply`() {
        val reply = assistant(tool("call-1"), UIMessagePart.Text("partial"))
        val current = Conversation.ofId(
            Uuid.random(),
            messages = listOf(reply.toMessageNode(), UIMessage.user("a new request").toMessageNode()),
        )

        assertNull(current.resumeFailedStep(reply.id))
        assertSame(reply, current.currentMessages.first())
    }

    @Test
    fun `resume truncates the eligible selected tail without changing other variants`() {
        val other = assistant(tool("other"))
        val reply = assistant(tool("call-1"), UIMessagePart.Text("partial"))
        val tail = MessageNode(messages = listOf(other, reply), selectIndex = 1)
        val current = Conversation.ofId(Uuid.random(), messages = listOf(tail))

        val prepared = checkNotNull(current.resumeFailedStep(reply.id))
        val preparedTail = prepared.messageNodes.single()
        assertEquals(tail.id, preparedTail.id)
        assertEquals(tail.selectIndex, preparedTail.selectIndex)
        assertSame(other, preparedTail.messages.first())
        assertEquals(reply.id, preparedTail.currentMessage.id)
        assertEquals(reply.parts.take(1), preparedTail.currentMessage.parts)
        assertTrue(preparedTail.currentMessage.interrupted)
    }

    @Test
    fun `successful resume can clear its own marker without changing another selected candidate`() {
        val reply = assistant(tool("call-1"), UIMessagePart.Text("completed output"))
        val other = assistant(tool("other"))
        val tail = MessageNode(messages = listOf(reply, other), selectIndex = 1)
        val current = Conversation.ofId(Uuid.random(), messages = listOf(tail))

        val settled = checkNotNull(current.clearFailedStepInterruption(tail.id, reply.id))
        assertSame(other, settled.currentMessages.single())
        assertFalse(settled.messageNodes.single().messages.first().interrupted)
        assertTrue(settled.currentMessages.single().interrupted)
        assertNull(settled.clearFailedStepInterruption(tail.id, reply.id))
        assertNull(settled.clearFailedStepInterruption(Uuid.random(), reply.id))
    }
}
