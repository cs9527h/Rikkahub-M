package me.rerere.rikkahub.service

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.isAwaitingToolApproval
import kotlin.uuid.Uuid

/**
 * 局部重试的计划：从哪一段继续、哪些工具结果会被复用。
 *
 * [parts] 是截断后的消息内容，末尾停在最后一个已执行工具上；[reusedToolCalls] 是保留的工具调用数，
 * 它们已经产生了真实副作用（写文件、发请求），续写时不能再次执行；[droppedParts] 是丢弃的失败步骤内容。
 */
internal data class FailedStepResume(
    val parts: List<UIMessagePart>,
    val reusedToolCalls: Int,
    val droppedParts: Int,
)

/**
 * 判断一条失败的助手消息能否从失败点继续，而不是整条重新生成。
 *
 * 条件：
 * 0. 消息被打上中断标记（生成中途失败，而不是正常结束）；
 * 1. 是助手消息，且已经有工具调用；
 * 2. 所有工具调用都有结果——有任何一个没执行完（比如进程被杀在工具执行中间），执行结果就是未知的，
 *    这时重放可能产生重复副作用，不能自动整条重来；
 * 3. 消息不只是一个空壳。
 *
 * 满足条件时截到最后一个工具调用为止，丢掉它之后那一步失败时留下的半截正文/思考。
 * 工具在 AgentLoop 里看到 `isExecuted` 就不会再执行，只把结果带给模型继续生成。
 */
internal fun UIMessage.planFailedStepResume(): FailedStepResume? {
    // 只有真正中断的消息才值得从断点继续；正常结束的回复再点就是重新生成
    if (!interrupted) return null
    if (role != MessageRole.ASSISTANT) return null
    val tools = getTools()
    if (tools.isEmpty()) return null
    // 有任一工具没有结果：执行状态未知，不能复用，也不能重放
    if (tools.any { !it.isExecuted || it.isPending }) return null
    val lastToolIndex = parts.indexOfLast { it is UIMessagePart.Tool }
    if (lastToolIndex < 0) return null
    val tail = parts.drop(lastToolIndex + 1)
    // 已经停在工具结果上：不用截断，直接续写
    if (tail.isEmpty()) {
        return FailedStepResume(parts = parts, reusedToolCalls = tools.size, droppedParts = 0)
    }
    return FailedStepResume(
        parts = parts.take(lastToolIndex + 1),
        reusedToolCalls = tools.size,
        droppedParts = tail.size,
    )
}

/** 这条消息是否值得显示「继续生成」入口：有已执行工具、且没有等待审批的调用。 */
internal fun UIMessage.canResumeFailedStep(): Boolean =
    planFailedStepResume() != null

/** 调用方必须在会话更新锁内对最新快照执行。无效时保持整份会话不变。 */
internal fun Conversation.resumeFailedStep(messageId: Uuid): Conversation? {
    if (!historyComplete || isAwaitingToolApproval) return null
    val node = messageNodes.lastOrNull() ?: return null
    val candidate = node.currentMessage
    if (candidate.id != messageId) return null
    val plan = candidate.planFailedStepResume() ?: return null
    return if (plan.droppedParts == 0) this
    else upsertMessage(node.id, candidate.copy(parts = plan.parts))
}

/** 只清除实际续写的候选，不切换分支，也不补回已删除的消息。 */
internal fun Conversation.clearFailedStepInterruption(nodeId: Uuid, messageId: Uuid): Conversation? {
    val node = messageNodes.lastOrNull { it.id == nodeId } ?: return null
    val message = node.messages.firstOrNull { it.id == messageId && it.interrupted } ?: return null
    return upsertMessage(node.id, message.copy(interrupted = false))
}
