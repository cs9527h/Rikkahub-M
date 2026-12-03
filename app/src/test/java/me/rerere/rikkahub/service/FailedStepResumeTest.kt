package me.rerere.rikkahub.service

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
