package me.rerere.ai.provider

import me.rerere.ai.provider.providers.claude.ClaudeStreamDecoder
import me.rerere.ai.provider.providers.google.InteractionsStreamDecoder
import me.rerere.ai.provider.providers.openai.ResponseApiStreamDecoder
import me.rerere.ai.provider.stream.SseEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.runCatching

/**
 * 中转/网关会在流里插入非协议载荷：纯文本心跳（`data: ping`）、`data: null`、非对象 JSON
 * （数组/原始值）或空 data。Chat Completions 与 Gemini generateContent 的解码器早已跳过这类事件，
 * Responses / Claude / Interactions 三个解码器此前直接 `parseToJsonElement(...).jsonObject`，
 * 遇到一行心跳就抛异常，整段回复在监听侧被当成失败收尾。
 *
 * 这里逐条回放畸形事件：必须不抛异常、产出空 chunk，且不污染解码器内部状态。
 */
class StreamDecoderHeartbeatGuardTest {

    private val heartbeatPayloads = listOf("ping", "null", "[]", "\"hello\"", "")

    @Test
    fun `responses decoder skips non protocol heartbeats instead of throwing`() {
        val decoder = ResponseApiStreamDecoder()
        heartbeatPayloads.forEach { raw ->
            val result = runCatching { decoder.accept(SseEvent(data = raw)) }
            assertTrue("Responses 解码器对 `$raw` 不应抛异常", result.isSuccess)
            assertTrue("心跳事件不应产出 chunk", result.getOrThrow().chunks.isEmpty())
        }
    }

    @Test
    fun `claude decoder skips non protocol heartbeats instead of throwing`() {
        val decoder = ClaudeStreamDecoder()
        heartbeatPayloads.forEach { raw ->
            val result = runCatching { decoder.accept(SseEvent(data = raw)) }
            assertTrue("Claude 解码器对 `$raw` 不应抛异常", result.isSuccess)
            assertTrue("心跳事件不应产出 chunk", result.getOrThrow().chunks.isEmpty())
        }
    }

    @Test
    fun `interactions decoder skips non protocol heartbeats instead of throwing`() {
        val decoder = InteractionsStreamDecoder()
        heartbeatPayloads.forEach { raw ->
            val result = runCatching { decoder.accept(SseEvent(data = raw)) }
            assertTrue("Interactions 解码器对 `$raw` 不应抛异常", result.isSuccess)
            assertTrue("心跳事件不应产出 chunk", result.getOrThrow().chunks.isEmpty())
        }
    }

    @Test
    fun `heartbeat events do not poison the responses decoder state`() {
        val decoder = ResponseApiStreamDecoder()
        heartbeatPayloads.forEach { decoder.accept(SseEvent(data = it)) }

        // 跳过心跳后，紧随其后的正常事件仍要能解码出正文增量。
        val result = decoder.accept(
            SseEvent(
                data = """{"type":"response.output_text.delta","item_id":"r1","output_index":0,"content_index":0,"delta":"Hi"}""",
            ),
        )
        val deltas = result.chunks.filterIsInstance<me.rerere.ai.ui.StreamChunk.TextDelta>()
        assertEquals(1, deltas.size)
        assertEquals("Hi", deltas.single().text)
    }
}
