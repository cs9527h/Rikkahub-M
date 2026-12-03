package me.rerere.ai.provider

import kotlinx.coroutines.runBlocking
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.mock.MockProviderGateway
import me.rerere.ai.provider.mock.ScriptedResponse
import me.rerere.ai.provider.mock.collectChunks
import me.rerere.ai.provider.providers.claude.ClaudeProvider
import me.rerere.ai.provider.providers.google.GoogleProvider
import me.rerere.ai.provider.providers.openai.OpenAIProvider
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-031 协议矩阵（二）：**流式 SSE 解码**。
 *
 * 每个用例都从 `streamText` 出去、经 OkHttp 的 SSE 读取器（真实的
 * `ServerSentEventReader`）、再经各家解码器回来，断言的是这条链路拼出来的通用流事件。
 * 直接调解码器只能证明「收到一个事件后怎么解释」，证明不了事件是怎么从字节流里切出来的
 * （`event:`/`id:`/多行 data、注释行、[DONE] 的收尾）。
 */
class ProviderStreamDecodeTest {

    private val gateway = MockProviderGateway()

    private fun model(id: String) = Model(modelId = id, displayName = id)

    private fun params(id: String) = TextGenerationParams(
        model = model(id),
        maxTokens = 256,
        reasoningLevel = ReasoningLevel.HIGH,
        sessionId = "fixed-session",
        privateRequest = true,
    )

    private fun user(text: String = "你好") = listOf(UIMessage.user(text))

    private fun List<StreamChunk>.text(): String =
        filterIsInstance<StreamChunk.TextDelta>().joinToString("") { it.text }

    private fun List<StreamChunk>.reasoning(): String =
        filterIsInstance<StreamChunk.ReasoningDelta>().joinToString("") { it.text }

    private fun List<StreamChunk>.toolInput(): String =
        filterIsInstance<StreamChunk.ToolCallDelta>().joinToString("") { it.inputDelta }

    private fun List<StreamChunk>.finish(): StreamChunk.Finish? =
        filterIsInstance<StreamChunk.Finish>().lastOrNull()

    @Test
    fun `chat completions decodes reasoning text tool call usage and finish`() = runBlocking<Unit> {
        gateway.respond(
            ScriptedResponse.sse(
                """
                data: {"id":"cmpl-1","model":"gpt-4o-mini","choices":[{"delta":{"role":"assistant","reasoning_content":"想一想"}}]}

                data: {"id":"cmpl-1","choices":[{"delta":{"content":"你好"}}]}

                data: {"id":"cmpl-1","choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","function":{"name":"search","arguments":"{\"q\":"}}]}}]}

                data: {"id":"cmpl-1","choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\"x\"}"}}]}}]}

                data: {"id":"cmpl-1","choices":[{"delta":{},"finish_reason":"tool_calls"}],"usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}}

                data: [DONE]

                """.trimIndent(),
            ),
        )
        val chunks = OpenAIProvider(gateway.client)
            .streamText(
                ProviderSetting.OpenAI(apiKey = "fixture", baseUrl = "https://api.openai.com/v1"),
                user(),
                params("gpt-4o-mini"),
            )
            .collectChunks()

        assertEquals("想一想", chunks.reasoning())
        assertEquals("你好", chunks.text())
        val start = chunks.filterIsInstance<StreamChunk.ToolCallStart>().single()
        assertEquals("search", start.toolName)
        assertEquals("""{"q":"x"}""", chunks.toolInput())
        assertEquals("call_1", chunks.filterIsInstance<StreamChunk.ToolCallEnd>().single().id)
        assertEquals(15, chunks.filterIsInstance<StreamChunk.Usage>().single().usage.totalTokens)
        assertEquals("tool_calls", chunks.finish()?.finishReason)
    }

    @Test
    fun `responses api decodes text tool call usage and terminal event`() = runBlocking<Unit> {
        gateway.respond(
            ScriptedResponse.sse(
                """
                data: {"type":"response.output_text.delta","item_id":"item_1","content_index":0,"output_index":0,"delta":"你好"}

                data: {"type":"response.output_item.added","output_index":1,"item":{"type":"function_call","id":"fc_1","call_id":"call_1","name":"search","arguments":""}}

                data: {"type":"response.function_call_arguments.delta","item_id":"fc_1","call_id":"call_1","delta":"{\"q\":\"x\"}"}

                data: {"type":"response.completed","response":{"id":"resp_1","model":"gpt-5","status":"completed","usage":{"input_tokens":10,"output_tokens":5,"total_tokens":15}}}

                """.trimIndent(),
            ),
        )
        val chunks = OpenAIProvider(gateway.client)
            .streamText(
                ProviderSetting.OpenAI(
                    apiKey = "fixture",
                    baseUrl = "https://api.openai.com/v1",
                    useResponseApi = true,
                ),
                user(),
                params("gpt-5"),
            )
            .collectChunks()

        assertEquals("你好", chunks.text())
        assertEquals("search", chunks.filterIsInstance<StreamChunk.ToolCallStart>().single().toolName)
        assertEquals("""{"q":"x"}""", chunks.toolInput())
        assertEquals(15, chunks.filterIsInstance<StreamChunk.Usage>().last().usage.totalTokens)
        assertEquals("completed", chunks.finish()?.finishReason)
    }

    @Test
    fun `claude decodes named events text tool call usage and stop reason`() = runBlocking<Unit> {
        gateway.respond(
            ScriptedResponse.sse(
                """
                event: message_start
                data: {"type":"message_start","message":{"id":"msg_1","model":"claude-sonnet-4","usage":{"input_tokens":10,"cache_read_input_tokens":2,"output_tokens":1}}}

                event: content_block_start
                data: {"type":"content_block_start","index":0,"content_block":{"type":"text","id":"blk_0"}}

                event: content_block_delta
                data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"你好"}}

                event: content_block_stop
                data: {"type":"content_block_stop","index":0}

                event: content_block_start
                data: {"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"toolu_1","name":"search","input":{}}}

                event: content_block_delta
                data: {"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"q\":\"x\"}"}}

                event: content_block_stop
                data: {"type":"content_block_stop","index":1}

                event: message_delta
                data: {"type":"message_delta","delta":{"stop_reason":"tool_use"},"usage":{"output_tokens":5}}

                event: message_stop
                data: {"type":"message_stop"}

                """.trimIndent(),
            ),
        )
        val chunks = ClaudeProvider(gateway.client)
            .streamText(
                ProviderSetting.Claude(apiKey = "fixture", baseUrl = "https://api.anthropic.com/v1"),
                user(),
                params("claude-sonnet-4"),
            )
            .collectChunks()

        assertEquals("你好", chunks.text())
        val start = chunks.filterIsInstance<StreamChunk.ToolCallStart>().single()
        assertEquals("search", start.toolName)
        assertEquals("toolu_1", start.id)
        assertEquals("""{"q":"x"}""", chunks.toolInput())
        assertEquals("tool_use", chunks.finish()?.finishReason)

        // usage 分两次到达（message_start 的输入 + message_delta 的输出），必须合并成一条
        val usage = chunks.filterIsInstance<StreamChunk.Usage>().last().usage
        assertEquals(12, usage.promptTokens)
        assertEquals(5, usage.completionTokens)
        assertEquals(2, usage.cachedTokens)
    }

    @Test
    fun `google decodes text function call usage and finish reason`() = runBlocking<Unit> {
        gateway.respond(
            ScriptedResponse.sse(
                """
                data: {"usageMetadata":{"promptTokenCount":10,"candidatesTokenCount":5,"totalTokenCount":15},"candidates":[{"content":{"parts":[{"text":"你"}]}}]}

                data: {"candidates":[{"content":{"parts":[{"functionCall":{"name":"search","args":{"q":"x"}}}]},"finishReason":"STOP"}]}

                """.trimIndent(),
            ),
        )
        val chunks = GoogleProvider(gateway.client)
            .streamText(
                ProviderSetting.Google(apiKey = "fixture", baseUrl = "https://generativelanguage.googleapis.com/v1beta"),
                user(),
                params("gemini-2.5-flash"),
            )
            .collectChunks()

        assertEquals("你", chunks.text())
        assertEquals("search", chunks.filterIsInstance<StreamChunk.ToolCallStart>().single().toolName)
        assertEquals("""{"q":"x"}""", chunks.toolInput())
        assertEquals(15, chunks.filterIsInstance<StreamChunk.Usage>().single().usage.totalTokens)
        assertEquals("STOP", chunks.finish()?.finishReason)
    }

    @Test
    fun `google tolerates keepalive and non json lines in the middle of the stream`() = runBlocking<Unit> {
        // 中转与网关会在流里插 `data: ping`、空 data、注释行；一条心跳不该毁掉整条回复
        gateway.respond(
            ScriptedResponse.sse(
                """
                data: {"candidates":[{"content":{"parts":[{"text":"你好"}]}}]}

                data: ping

                data: null

                : keep-alive comment
                data: {"candidates":[{"content":{"parts":[{"text":"，世界"}]},"finishReason":"STOP"}]}

                """.trimIndent(),
            ),
        )
        val chunks = GoogleProvider(gateway.client)
            .streamText(
                ProviderSetting.Google(apiKey = "fixture", baseUrl = "https://generativelanguage.googleapis.com/v1beta"),
                user(),
                params("gemini-2.5-flash"),
            )
            .collectChunks()

        assertEquals("你好，世界", chunks.text())
        assertEquals("STOP", chunks.finish()?.finishReason)
    }

    @Test
    fun `google surfaces an error payload delivered inside a 200 stream`() = runBlocking<Unit> {
        // Gemini / Vertex 与部分中转会在 200 的流里下发错误体；静默忽略只会让用户看到空回复
        gateway.respond(
            ScriptedResponse.sse(
                "data: {\"error\":{\"code\":429,\"message\":\"Quota exceeded for quota metric\",\"status\":\"RESOURCE_EXHAUSTED\"}}\n\n",
            ),
        )
        val failure = runCatching {
            GoogleProvider(gateway.client)
                .streamText(
                    ProviderSetting.Google(
                        apiKey = "fixture",
                        baseUrl = "https://generativelanguage.googleapis.com/v1beta",
                    ),
                    user(),
                    params("gemini-2.5-flash"),
                )
                .collectChunks()
        }.exceptionOrNull()

        assertNotNull("流内错误必须抛出来，而不是当成正常结束", failure)
        assertTrue(
            "错误消息要带上服务端原文：${failure?.message}",
            failure?.message.orEmpty().contains("Quota exceeded"),
        )
    }

    @Test
    fun `claude surfaces an error payload that arrives without the sse event field`() = runBlocking<Unit> {
        // 部分网关只下发 data，把事件名塞在 type 字段里；只认 `event: error` 会漏掉它
        gateway.respond(
            ScriptedResponse.sse(
                "data: {\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"Overloaded\"}}\n\n",
            ),
        )
        val failure = runCatching {
            ClaudeProvider(gateway.client)
                .streamText(
                    ProviderSetting.Claude(apiKey = "fixture", baseUrl = "https://api.anthropic.com/v1"),
                    user(),
                    params("claude-sonnet-4"),
                )
                .collectChunks()
        }.exceptionOrNull()

        assertNotNull("流内错误必须抛出来，而不是当成正常结束", failure)
        assertTrue(
            "错误消息要带上服务端原文：${failure?.message}",
            failure?.message.orEmpty().contains("Overloaded"),
        )
    }

    @Test
    fun `chat completions surfaces an error object delivered inside a 200 stream`() = runBlocking<Unit> {
        gateway.respond(
            ScriptedResponse.sse(
                "data: {\"error\":{\"message\":\"context length exceeded\",\"type\":\"invalid_request_error\"}}\n\n",
            ),
        )
        val failure = runCatching {
            OpenAIProvider(gateway.client)
                .streamText(
                    ProviderSetting.OpenAI(apiKey = "fixture", baseUrl = "https://api.openai.com/v1"),
                    user(),
                    params("gpt-4o-mini"),
                )
                .collectChunks()
        }.exceptionOrNull()

        assertNotNull("流内错误必须抛出来", failure)
        assertTrue(
            "错误消息要带上服务端原文：${failure?.message}",
            failure?.message.orEmpty().contains("context length exceeded"),
        )
    }

    @Test
    fun `assistant text order is preserved across interleaved reasoning and text`() = runBlocking<Unit> {
        // 推理与正文交替到达：抓到的正文顺序必须是原样的，不能被重排
        gateway.respond(
            ScriptedResponse.sse(
                """
                data: {"id":"cmpl-2","choices":[{"delta":{"reasoning_content":"甲"}}]}

                data: {"id":"cmpl-2","choices":[{"delta":{"content":"一"}}]}

                data: {"id":"cmpl-2","choices":[{"delta":{"reasoning_content":"乙"}}]}

                data: {"id":"cmpl-2","choices":[{"delta":{"content":"二"}}]}

                data: [DONE]

                """.trimIndent(),
            ),
        )
        val chunks = OpenAIProvider(gateway.client)
            .streamText(
                ProviderSetting.OpenAI(apiKey = "fixture", baseUrl = "https://api.openai.com/v1"),
                user(),
                params("gpt-4o-mini"),
            )
            .collectChunks()

        assertEquals("一二", chunks.text())
        assertEquals("甲乙", chunks.reasoning())
        // 正文必须整段发出去：丢一个 delta 用户就会看到错字/少字（#1295 的回归点）
        assertEquals(2, chunks.filterIsInstance<StreamChunk.TextDelta>().size)
    }

}
