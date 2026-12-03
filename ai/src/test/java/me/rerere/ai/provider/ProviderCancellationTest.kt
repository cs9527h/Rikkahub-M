package me.rerere.ai.provider

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import me.rerere.ai.provider.mock.MockProviderGateway
import me.rerere.ai.provider.mock.ScriptedResponse
import me.rerere.ai.provider.providers.claude.ClaudeProvider
import me.rerere.ai.provider.providers.google.GoogleProvider
import me.rerere.ai.provider.providers.openai.OpenAIProvider
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * RM-031 协议矩阵（四）：**取消**。
 *
 * 用户点「停止」后必须真的把 HTTP 请求断掉，否则连接一直挂着，token 也还在计费。
 * 这里让模拟服务只吐一条事件就挂住连接，然后取消收集协程，断言 OkHttp 的
 * `Call.isCanceled()` 变真——`awaitClose { eventSource.cancel() }` 这条链路只有真的
 * 跑一遍才测得到；直接调 `flow.collect` 或者 mock 掉 eventSource 都证不了这件事。
 */
class ProviderCancellationTest {

    private val gateway = MockProviderGateway()

    private enum class Protocol { CHAT, RESPONSES, CLAUDE, GOOGLE }

    private fun params(id: String) = TextGenerationParams(
        model = Model(modelId = id, displayName = id),
        maxTokens = 256,
        sessionId = "fixed-session",
        privateRequest = true,
    )

    private val user = listOf(UIMessage.user("你好"))

    private suspend fun flowFor(protocol: Protocol): Flow<StreamChunk> = when (protocol) {
        Protocol.CHAT -> OpenAIProvider(gateway.client).streamText(
            ProviderSetting.OpenAI(apiKey = "fixture", baseUrl = "https://api.openai.com/v1"),
            user,
            params("gpt-4o-mini"),
        )

        Protocol.RESPONSES -> OpenAIProvider(gateway.client).streamText(
            ProviderSetting.OpenAI(
                apiKey = "fixture",
                baseUrl = "https://api.openai.com/v1",
                useResponseApi = true,
            ),
            user,
            params("gpt-5"),
        )

        Protocol.CLAUDE -> ClaudeProvider(gateway.client).streamText(
            ProviderSetting.Claude(apiKey = "fixture", baseUrl = "https://api.anthropic.com/v1"),
            user,
            params("claude-sonnet-4"),
        )

        Protocol.GOOGLE -> GoogleProvider(gateway.client).streamText(
            ProviderSetting.Google(apiKey = "fixture", baseUrl = "https://generativelanguage.googleapis.com/v1beta"),
            user,
            params("gemini-2.5-flash"),
        )
    }

    /** 每条协议的第一条事件：只要能解出一个 chunk，就说明流已经建立起来了 */
    private fun firstEvent(protocol: Protocol): String = when (protocol) {
        Protocol.CHAT -> """data: {"id":"c","choices":[{"delta":{"content":"一"}}]}""" + "\n\n"
        Protocol.RESPONSES ->
            """data: {"type":"response.output_text.delta","item_id":"i","content_index":0,"delta":"一"}""" + "\n\n"
        Protocol.CLAUDE ->
            "event: content_block_start\n" +
                """data: {"type":"content_block_start","index":0,"content_block":{"type":"text","id":"blk"}}""" +
                "\n\n"
        Protocol.GOOGLE -> """data: {"candidates":[{"content":{"parts":[{"text":"一"}]}}]}""" + "\n\n"
    }

    private fun assertCancelPropagates(protocol: Protocol) {
        gateway.respond(ScriptedResponse.stalled(firstEvent(protocol)))
        val received = AtomicInteger(0)

        runBlocking {
            val job = launch {
                flowFor(protocol).collect { received.incrementAndGet() }
            }
            // 等到第一条事件真的到达，确认连接与解码都已就绪
            withTimeout(10_000) {
                while (received.get() == 0) delay(10)
            }
            val call = checkNotNull(gateway.lastCall) { "请求没有到达 OkHttp" }
            assertTrue("$protocol 取消前调用不该是已取消状态", !call.isCanceled())

            job.cancelAndJoin()

            val canceled = withTimeoutOrNull(5_000) {
                while (!call.isCanceled()) delay(10)
                true
            }
            assertTrue("$protocol 的取消没有传到 OkHttp 调用", canceled == true)
        }
    }

    @Test
    fun `cancelling chat completions cancels the http call`() = assertCancelPropagates(Protocol.CHAT)

    @Test
    fun `cancelling responses cancels the http call`() = assertCancelPropagates(Protocol.RESPONSES)

    @Test
    fun `cancelling claude cancels the http call`() = assertCancelPropagates(Protocol.CLAUDE)

    @Test
    fun `cancelling google cancels the http call`() = assertCancelPropagates(Protocol.GOOGLE)
}
