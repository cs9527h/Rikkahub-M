package me.rerere.ai.agent

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.util.HttpFailureException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * RM-028：备用模型只在「这一步的模型请求失败」后切换一次。
 *
 * 这里验证的是边界，不是供应商实现：失败分类、切换次数、已经产生内容/已经执行工具时不重放、
 * 以及切换后消息记录实际回答的模型。
 */
class AgentFailoverTest {
    private val primaryModel = Model(modelId = "primary", displayName = "Primary")
    private val fallbackModel = Model(modelId = "fallback", displayName = "Fallback")

    private fun hooks(model: Model = primaryModel) = object : AgentHooks {
        override suspend fun prepareStep(messages: List<UIMessage>): StepRequest =
            StepRequest(messages, TextGenerationParams(model = model))
    }

    private fun request(
        primary: FailoverProvider,
        fallback: FailoverProvider? = null,
        stream: Boolean = true,
        tools: List<Tool> = emptyList(),
        messages: List<UIMessage> = listOf(UIMessage.user("hi")),
    ) = AgentRequest(
        provider = primary,
        providerSetting = ProviderSetting.OpenAI(),
        messages = messages,
        tools = tools,
        stream = stream,
        retry = RetryPolicy.NONE,
        failover = fallback?.let {
            FailoverTarget(
                provider = it,
                providerSetting = ProviderSetting.OpenAI(),
                model = fallbackModel,
            )
        },
    )

    @Test
    fun `retryable failure switches to fallback and records the actual model`() = runTest {
        val primary = FailoverProvider().apply { stream { throw IOException("connection reset") } }
        val fallback = FailoverProvider().apply { stream { text("answered"); finish() } }

        val events = runAgent(request(primary, fallback), hooks()).toList()

        val finished = events.filterIsInstance<AgentEvent.Finished>().single()
        assertEquals(AgentFinishReason.Completed, finished.reason)
        assertEquals(listOf("answered"), finished.message.texts())
        assertEquals(fallbackModel.id, finished.message.modelId)
        val failover = events.filterIsInstance<AgentEvent.Failover>().single()
        assertEquals(primaryModel.id, failover.fromModelId)
        assertEquals(fallbackModel.id, failover.toModelId)
        assertEquals("Fallback", failover.toModelName)
        assertEquals(1, fallback.requests.size)
        // 备用请求拿到的是同一条步骤消息，没有把上一步的工具结果丢掉
        assertEquals(listOf("hi"), fallback.requests.single().messages.last().texts())
    }

    @Test
    fun `authentication failure does not switch models`() = runTest {
        val primary = FailoverProvider().apply {
            stream { throw HttpFailureException(IOException("unauthorized"), 401) }
        }
        val fallback = FailoverProvider().apply { stream { text("should not run"); finish() } }

        val error = runCatching { runAgent(request(primary, fallback), hooks()).toList() }.exceptionOrNull()

        assertTrue(error is HttpFailureException)
        assertEquals(0, fallback.requests.size)
    }

    @Test
    fun `a stream that already produced content is not replayed on the fallback`() = runTest {
        val primary = FailoverProvider().apply {
            stream {
                text("partial answer")
                throw IOException("socket closed")
            }
        }
        val fallback = FailoverProvider().apply { stream { text("should not run"); finish() } }

        val error = runCatching { runAgent(request(primary, fallback), hooks()).toList() }.exceptionOrNull()

        assertTrue(error is IOException)
        assertEquals(0, fallback.requests.size)
    }

    @Test
    fun `tools executed before the failure are not executed again`() = runTest {
        var executions = 0
        val search = Tool(
            name = "search",
            description = "search",
            needsApproval = { false },
            execute = {
                executions++
                listOf(UIMessagePart.Text("tool result"))
            },
        )
        val primary = FailoverProvider().apply {
            stream {
                toolCall("call-1", "search")
                finish()
            }
            stream { throw IOException("server down") }
        }
        val fallback = FailoverProvider().apply {
            stream { text("done"); finish() }
        }

        val events = runAgent(request(primary, fallback, tools = listOf(search)), hooks()).toList()

        val finished = events.filterIsInstance<AgentEvent.Finished>().single()
        assertEquals(listOf("done"), finished.message.texts())
        assertEquals(1, executions)
        assertEquals(1, fallback.requests.size)
        // 切到备用模型时，之前执行过的工具结果仍在上下文里，且标记为已执行
        val tool = fallback.requests.single().messages.last().getTools().single()
        assertEquals("call-1", tool.toolCallId)
        assertTrue(tool.isExecuted)
        assertEquals(listOf(UIMessagePart.Text("tool result")), tool.output)
    }

    @Test
    fun `non-streaming generation also fails over once`() = runTest {
        val primary = FailoverProvider().apply {
            result { throw IOException("timeout") }
        }
        val fallback = FailoverProvider().apply {
            result {
                TextGenerationResult(
                    id = "result",
                    model = fallbackModel.modelId,
                    message = UIMessage(
                        role = MessageRole.ASSISTANT,
                        parts = listOf(UIMessagePart.Text("answer from fallback")),
                    ),
                    usage = TokenUsage(promptTokens = 10, completionTokens = 5),
                )
            }
        }

        val finished = runAgent(request(primary, fallback, stream = false), hooks()).toList()
            .filterIsInstance<AgentEvent.Finished>().single()

        assertEquals(listOf("answer from fallback"), finished.message.texts())
        assertEquals(fallbackModel.id, finished.message.modelId)
        assertEquals(1, fallback.requests.size)
    }
}

/** 记录每次请求，并按顺序返回预设的流或非流结果。 */
private class FailoverProvider : Provider<ProviderSetting> {
    data class Request(
        val messages: List<UIMessage>,
        val params: TextGenerationParams,
        val setting: ProviderSetting,
    )

    val requests = mutableListOf<Request>()
    private val streams = ArrayDeque<suspend FlowCollector<StreamChunk>.() -> Unit>()
    private val results = ArrayDeque<suspend () -> TextGenerationResult>()

    fun stream(block: suspend FlowCollector<StreamChunk>.() -> Unit) {
        streams += block
    }

    fun result(block: suspend () -> TextGenerationResult) {
        results += block
    }

    override suspend fun listModels(providerSetting: ProviderSetting): List<Model> = emptyList()

    override suspend fun generateText(
        providerSetting: ProviderSetting,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): TextGenerationResult {
        requests += Request(messages, params, providerSetting)
        return results.removeFirst().invoke()
    }

    override suspend fun streamText(
        providerSetting: ProviderSetting,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): Flow<StreamChunk> {
        requests += Request(messages, params, providerSetting)
        val block = streams.removeFirst()
        return flow { block() }
    }
}

private suspend fun FlowCollector<StreamChunk>.text(text: String, id: String = "text") {
    emit(StreamChunk.TextStart(id))
    emit(StreamChunk.TextDelta(id, text))
    emit(StreamChunk.TextEnd(id))
}

private suspend fun FlowCollector<StreamChunk>.toolCall(id: String, name: String, input: String = "{}") {
    emit(StreamChunk.ToolCallStart(id, name))
    emit(StreamChunk.ToolCallDelta(id, inputDelta = input))
    emit(StreamChunk.ToolCallEnd(id))
}

private suspend fun FlowCollector<StreamChunk>.finish() {
    emit(StreamChunk.Finish(finishReason = "stop"))
}

private fun UIMessage.texts(): List<String> = parts.filterIsInstance<UIMessagePart.Text>().map { it.text }
