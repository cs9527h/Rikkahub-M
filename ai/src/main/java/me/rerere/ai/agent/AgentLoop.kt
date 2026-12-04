package me.rerere.ai.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.sum
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.ui.StreamChunkHandler
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.finishReasoning
import me.rerere.ai.util.json
import me.rerere.ai.util.toolArgumentsMessage
import me.rerere.ai.util.toolFailureMessage
import me.rerere.ai.util.toolInterruptedMessage
import me.rerere.ai.util.toolNotFoundMessage
import me.rerere.common.android.Logging
import me.rerere.common.util.formatExceptionForLog
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource

// 输出为空的工具会被当成没执行过，之后每一步都会再执行一次，所以换成占位文本
private const val EMPTY_TOOL_OUTPUT = "(no output)"

// 只回思考内容、正文为空时最多再重试一次；两次都空说明不是偶发抖动，交给界面报错
private const val EMPTY_REPLY_RETRIES = 1

private class StreamChunkHandlingException(override val cause: Throwable) : RuntimeException(cause)

/** 一次工具执行的结果与耗时；[success] 只用于匿名计数，不携带工具名/参数/输出。 */
private data class ToolRun(
    val output: List<UIMessagePart>,
    val success: Boolean,
    val durationMs: Long = 0,
)

internal class AgentLoop(
    private val request: AgentRequest,
    private val hooks: AgentHooks,
    private val events: FlowCollector<AgentEvent>,
) {
    private val history: List<UIMessage>

    // 本轮的助手消息；新的一轮在第一次请求模型时才创建
    private var message: UIMessage?

    init {
        val last = request.messages.lastOrNull()
        if (last?.role == MessageRole.ASSISTANT) {
            history = request.messages.dropLast(1)
            message = last
        } else {
            history = request.messages
            message = null
        }
    }

    suspend fun run() {
        settleInterruptedToolExecutions()
        var steps = 0
        while (true) {
            val current = message
            var toolsExecuted = false
            if (current != null && current.getTools().any { !it.isExecuted }) {
                val pending = requestApprovals(current)
                if (pending.isNotEmpty()) return finish(AgentFinishReason.AwaitingApproval(pending))
                executeTools()
                toolsExecuted = true
            } else if (current != null && steps > 0) {
                return finish(AgentFinishReason.Completed)
            }
            if (steps == request.maxSteps) return finish(AgentFinishReason.StepLimitReached)
            // 只在刚执行完工具时问：接着一条已经执行完的消息继续时不问，否则暂停之后再运行又会立刻暂停
            if (toolsExecuted && hooks.shouldPause(checkNotNull(message))) return finish(AgentFinishReason.Paused)
            generateStep()
            steps++
        }
    }

    /**
     * 上一次运行在副作用工具执行途中被打断时（开始时间已落盘、结果为空），不再自动重跑。
     *
     * 只看可能改变外部状态的工具：读类工具重跑没有副作用，让模型直接拿到结果更省一步。
     * 标记过的工具会带着一条可解释的失败结果回给模型，让它先核对当前状态再决定是否再次调用。
     */
    private suspend fun settleInterruptedToolExecutions() {
        val current = message ?: return
        if (current.getTools().none { it.isUnfinishedSideEffect() }) return
        update(
            current.copy(
                parts = current.parts.map { part ->
                    if (part is UIMessagePart.Tool && part.isUnfinishedSideEffect()) {
                        part.copy(
                            output = errorOutput(toolInterruptedMessage(part.toolName)),
                            finishedAt = part.finishedAt ?: Clock.System.now(),
                        )
                    } else {
                        part
                    }
                }
            )
        )
    }

    private fun UIMessagePart.Tool.isUnfinishedSideEffect(): Boolean =
        startedAt != null && !isExecuted && findTool(toolName)?.sideEffects == true

    // 新的工具调用按定义判断是否需要审批，需要的标为 Pending；返回仍在等待审批的调用
    private suspend fun requestApprovals(current: UIMessage): Set<String> {
        val updated = current.copy(
            parts = current.parts.map { part ->
                if (part is UIMessagePart.Tool && !part.isExecuted &&
                    part.approvalState == ToolApprovalState.Auto &&
                    findTool(part.toolName)?.needsApproval?.invoke(part.inputAsJson()) == true
                ) {
                    part.copy(approvalState = ToolApprovalState.Pending)
                } else {
                    part
                }
            }
        )
        if (updated != current) update(updated)
        return updated.getTools().filter { it.isPending }.mapTo(LinkedHashSet()) { it.toolCallId }
    }

    /** 本轮已经切换到的备用模型；一旦切过去，后续步骤都继续用它，不来回跳。 */
    private var activeFailover: FailoverTarget? = null

    /** 当前这一步是否已经向界面交付过任何流式块；有内容就不能重放，避免重复计费和重复展示。 */
    private var partialStepReceived = false

    private suspend fun generateStep() {
        appendPendingParts()
        val current = message
        val step = hooks.prepareStep(if (current == null) history else history + current)
        var active = activeFailover
        var params = if (active != null) {
            step.params.copy(model = active.model, tools = request.tools)
        } else {
            step.params.copy(tools = request.tools)
        }
        // 只带着追加内容创建的消息还没有模型 id；切换后消息要显示实际回答的模型
        var base = current?.let { it.copy(modelId = active?.model?.id ?: it.modelId ?: params.model.id) }
            ?: UIMessage(
                role = MessageRole.ASSISTANT,
                parts = emptyList(),
                modelId = params.model.id,
            )
        var stepProvider = active?.provider ?: request.provider
        var stepProviderSetting = active?.providerSetting ?: request.providerSetting
        partialStepReceived = false
        var attempt = 0
        while (true) {
            val generated = try {
                if (request.stream) {
                    stream(step.messages, params, base, stepProvider, stepProviderSetting)
                } else {
                    generate(step.messages, params, base, stepProvider, stepProviderSetting)
                }
            } catch (error: Throwable) {
                // 只处理「这一步的模型请求失败」，而且只切一次。鉴权、模型不存在、
                // 用户取消、已经产生过内容或已经执行过工具的情况都不切：
                // 前两种换了也没用，后两种重放会重复扣费或重复副作用。
                val target = request.failover
                if (active == null && target != null && !partialStepReceived && isRetryableFailure(error)) {
                    val fromModelId = base.modelId
                    active = target
                    activeFailover = target
                    partialStepReceived = false
                    attempt = 0
                    stepProvider = target.provider
                    stepProviderSetting = target.providerSetting
                    params = params.copy(model = target.model)
                    base = base.copy(modelId = target.model.id)
                    events.emit(
                        AgentEvent.Failover(
                            fromModelId = fromModelId,
                            toModelId = target.model.id,
                            toModelName = target.model.displayName,
                            cause = error,
                        )
                    )
                    continue
                }
                throw error
            }
            // 只认这一步新加的部件：续写和工具之后的步骤，base 里本来就有正文或工具结果
            if (generated.hasReplyContent(from = base.parts.size)) {
                update(hooks.finishStep(generated, newPartsFrom = base.parts.size).copy(finishedAt = now()))
                return
            }
            // 供应商偶尔只回一段思考内容就收尾（DeepSeek 上遇到过），正文为空。
            // 重试一次；仍为空就抛错让界面显示"回复中断、可重试"，不能留一条只有
            // "思考了 N 秒"、正文永远空白的消息。
            if (attempt >= EMPTY_REPLY_RETRIES) throw EmptyModelReplyException()
            attempt++
        }
    }

    /** 这一步是否真的产出了给用户看的东西：正文、工具调用或图片；纯思考不算。 */
    private fun UIMessage.hasReplyContent(from: Int): Boolean = parts.drop(from).any { part ->
        (part is UIMessagePart.Text && part.text.isNotBlank()) ||
            part is UIMessagePart.Tool ||
            part is UIMessagePart.Image
    }

    // 续写普通回复时最后一个 part 不是执行完的工具或通知，这时追加会把续写变成新的一轮
    private suspend fun appendPendingParts() {
        val current = message
        if (current != null && !current.parts.lastOrNull().isModelsTurn()) return
        val parts = hooks.pendingParts()
        if (parts.isEmpty()) return
        val base = current ?: UIMessage(role = MessageRole.ASSISTANT, parts = emptyList())
        update(base.copy(parts = base.parts + parts))
    }

    private suspend fun stream(
        messages: List<UIMessage>,
        params: TextGenerationParams,
        base: UIMessage,
        provider: Provider<ProviderSetting>,
        providerSetting: ProviderSetting,
    ): UIMessage {
        // 多轮工具调用共用同一条助手消息，消息上已有的 usage 和耗时来自之前的步骤。
        // 本步从清空的统计开始（merge 只适合同一次请求内的快照），再与之前的步骤累加。
        val stepStart = base.copy(usage = null, generationTimeMs = null)
        return try {
            withRetry(request.retry, onRetry = { events.emit(AgentEvent.Retrying(it)) }) {
                // 每次重试都从本步开始时的消息重新合并，不会把重试的响应接在已经展示的半截回复后面；
                // 各次尝试共用同一个消息 id，调用方直接覆盖即可。
                val handler = StreamChunkHandler(params.model)
                var attempt = stepStart
                var firstChunk: TimeMark? = null
                provider.streamText(providerSetting, messages, params).collect { chunk ->
                    try {
                        val mark = firstChunk ?: TimeSource.Monotonic.markNow().also { firstChunk = it }
                        partialStepReceived = true
                        attempt = handler.handle(listOf(attempt), chunk).single()
                        preview(attempt.withStepStats(base, mark.elapsedNow()), newPartsFrom = base.parts.size)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        // 合并失败或下游处理失败都不是网络故障，不能重放模型请求
                        throw StreamChunkHandlingException(e)
                    }
                }
                attempt.withStepStats(base, firstChunk?.elapsedNow() ?: Duration.ZERO)
            }
        } catch (e: StreamChunkHandlingException) {
            throw e.cause
        }
    }

    private suspend fun generate(
        messages: List<UIMessage>,
        params: TextGenerationParams,
        base: UIMessage,
        provider: Provider<ProviderSetting>,
        providerSetting: ProviderSetting,
    ): UIMessage {
        // 非流式拿不到首 token 时间，只能统计最后一次尝试的整个请求耗时
        var requestMark = TimeSource.Monotonic.markNow()
        val result = withRetry(request.retry, onRetry = { events.emit(AgentEvent.Retrying(it)) }) {
            requestMark = TimeSource.Monotonic.markNow()
            provider.generateText(providerSetting, messages, params)
        }
        val requestTime = requestMark.elapsedNow()
        // 和流式一样只追加 part，不并进之前步骤的文本或推理里，否则 newPartsFrom 之后就不全是这一步的内容了。
        // 一次请求只有一份 usage；没有返回时保持为空，累加时沿用之前步骤的统计
        val generated = base.copy(
            parts = base.parts + result.message.parts,
            annotations = result.message.annotations.ifEmpty { base.annotations },
            modelId = params.model.id,
            usage = result.usage,
        ).finishReasoning().withStepStats(base, requestTime)
        preview(generated, newPartsFrom = base.parts.size)
        return generated
    }

    // 按调用顺序逐个执行，每执行完一个就更新一次，中途取消时已经执行的结果不会丢
    private suspend fun executeTools() {
        val tools = checkNotNull(message).getTools().filter { !it.isExecuted }
        for (tool in tools) {
            // 只给真正运行的工具计时；开始时先写一次，界面才能在执行中实时显示耗时
            val runs = tool.approvalState == ToolApprovalState.Auto || tool.approvalState == ToolApprovalState.Approved
            if (runs) {
                updateTool(tool.toolCallId) { it.copy(startedAt = Clock.System.now(), finishedAt = null) }
                // 副作用工具在动手前把「已开始」落盘：中途被杀后下一次运行才不会重跑同一次写入/点击。
                if (findTool(tool.toolName)?.sideEffects == true) {
                    persistToolStart(tool.toolCallId)
                }
            }
            val output = execute(tool)
            updateTool(tool.toolCallId) {
                it.copy(output = output.output, finishedAt = if (runs) Clock.System.now() else it.finishedAt)
            }
            if (runs) {
                // 只上报成功与否和耗时；工具名、参数、输出可能带用户自定义内容，一律不采集
                runCatching { hooks.onToolExecuted(output.success, output.durationMs) }
            }
        }
    }

    private suspend fun persistToolStart(toolCallId: String) {
        val current = checkNotNull(message)
        val started = current.getTools().firstOrNull { it.toolCallId == toolCallId } ?: return
        try {
            hooks.onToolExecutionStarted(current, started)
        } catch (e: CancellationException) {
            // 用户停止时不能再继续执行工具
            throw e
        } catch (e: Throwable) {
            // 落盘失败只降低恢复精度，不阻止这次调用；取消语义已经在上面单独处理
            Logging.log("AgentLoop.tool", formatExceptionForLog("tool.start-checkpoint", e))
        }
    }

    private suspend fun updateTool(toolCallId: String, transform: (UIMessagePart.Tool) -> UIMessagePart.Tool) {
        val current = checkNotNull(message)
        update(
            current.copy(
                parts = current.parts.map { part ->
                    if (part is UIMessagePart.Tool && part.toolCallId == toolCallId) transform(part) else part
                }
            )
        )
    }

    private suspend fun execute(tool: UIMessagePart.Tool): ToolRun {
        val started = TimeSource.Monotonic.markNow()
        val run = when (val state = tool.approvalState) {
            is ToolApprovalState.Denied -> ToolRun(
                errorOutput(
                    "Tool execution denied by user. Reason: ${state.reason.ifBlank { "No reason provided" }}"
                ),
                success = false,
            )

            is ToolApprovalState.Answered -> ToolRun(listOf(UIMessagePart.Text(state.answer)), success = true)
            ToolApprovalState.Auto, ToolApprovalState.Approved -> runTool(tool)
            ToolApprovalState.Pending -> error("Tool ${tool.toolCallId} is still waiting for approval")
        }
        return run.copy(durationMs = started.elapsedNow().inWholeMilliseconds)
    }

    private suspend fun runTool(tool: UIMessagePart.Tool): ToolRun {
        val definition = findTool(tool.toolName)
            ?: return ToolRun(errorOutput(toolNotFoundMessage(tool.toolName)), success = false)
        val args = try {
            json.parseToJsonElement(tool.input.ifBlank { "{}" })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 解析失败原文里可能带用户数据；只说明「参数不是合法 JSON」，不回显输入。
            Logging.log("AgentLoop.tool", formatExceptionForLog("tool.args", e))
            return ToolRun(errorOutput(toolArgumentsMessage(tool.toolName)), success = false)
        }
        return try {
            val output = definition.execute(args).ifEmpty { listOf(UIMessagePart.Text(EMPTY_TOOL_OUTPUT)) }
            ToolRun(output, success = true)
        } catch (e: CancellationException) {
            // 取消必须向上传播，否则停止生成会被误报为工具执行错误
            throw e
        } catch (e: Throwable) {
            // 只把分类后的短文案交给模型；异常 message/堆栈可能含响应体、URL 或路径，落日志时也已脱敏。
            Logging.log("AgentLoop.tool", formatExceptionForLog("tool.execute", e))
            ToolRun(errorOutput(toolFailureMessage(tool.toolName, e)), success = false)
        }
    }

    private fun findTool(name: String) = request.tools.find { it.name == name }

    private suspend fun update(updated: UIMessage) {
        message = updated
        events.emit(AgentEvent.MessageUpdated(updated))
    }

    // 生成中途的内容只发给调用方，这一步结束前循环内部一直基于原始内容合并
    private suspend fun preview(generating: UIMessage, newPartsFrom: Int) {
        events.emit(AgentEvent.MessageUpdated(hooks.previewStep(generating, newPartsFrom)))
    }

    private suspend fun finish(reason: AgentFinishReason) {
        events.emit(AgentEvent.Finished(checkNotNull(message), reason))
    }
}

private fun UIMessagePart?.isModelsTurn() =
    (this is UIMessagePart.Tool && isExecuted) || this is UIMessagePart.Notice

private fun errorOutput(error: String): List<UIMessagePart> =
    listOf(UIMessagePart.Text(buildJsonObject { put("error", error) }.toString()))

// 把本步的 usage 和生成耗时累加到之前步骤的统计上；接收者只带本步的 usage
private fun UIMessage.withStepStats(stepBase: UIMessage, stepTime: Duration): UIMessage = copy(
    usage = stepBase.usage.sum(usage),
    generationTimeMs = (stepBase.generationTimeMs ?: 0L) + stepTime.inWholeMilliseconds,
    // 上下文占用只看最后一次请求，usage 是多步累计值；本步没返回 usage 时沿用之前步骤的
    lastUsage = usage ?: stepBase.lastUsage,
    stepCount = (stepBase.stepCount ?: 0) + 1,
)

private fun now() = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
