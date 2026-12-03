package me.rerere.ai.provider

import kotlinx.coroutines.runBlocking
import me.rerere.ai.core.TokenUsage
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
 * RM-031 计费口径：**输入 / 输出 / 推理 / 缓存读 / 缓存写** 五类 token 的拆分。
 *
 * [TokenUsage] 把五类分开记录，是因为它们的单价不同：缓存读通常打折、缓存写要加价、
 * 推理 token 是 `completionTokens` 的子集（不能既按输出价再按推理价各算一次）。
 * 因此「字段有没有落到该落的位置」直接决定账单对不对，光断言 `totalTokens` 不够——
 * 四个协议的 usage 报文结构完全不同，同一个错位在总数上可能正好看不出来。
 *
 * 每个用例都从真实 Provider 入口 `streamText` / `generateText` 出发，经真实 OkHttp 与
 * 真实 SSE 读取器，只把网络换成本地拦截器（见 [MockProviderGateway]）。
 *
 * 断言依据是各协议自己的 usage 报文，不是本仓库的简化模型：
 * - OpenAI Chat Completions：`prompt_tokens_details.cached_tokens`、`completion_tokens_details.reasoning_tokens`；
 * - OpenAI Responses：`input_tokens_details.cached_tokens`、`output_tokens_details.reasoning_tokens`；
 * - Anthropic Messages：`input_tokens` / `cache_read_input_tokens` / `cache_creation_input_tokens`
 *   （`input_tokens` **不含**缓存部分，必须相加才是完整输入）；
 * - Gemini generateContent：`promptTokenCount` / `candidatesTokenCount` / `thoughtsTokenCount`
 *   / `cachedContentTokenCount`（思考 token 单独一列，但候选 token 不含它）。
 */
class ProviderTokenUsageSplitTest {

    private val gateway = MockProviderGateway()

    private fun params(id: String) = TextGenerationParams(
        model = Model(modelId = id, displayName = id),
        maxTokens = 256,
        sessionId = "fixed-session",
        privateRequest = true,
    )

    private val user = listOf(UIMessage.user("你好"))

    private fun List<StreamChunk>.usage(): TokenUsage? =
        filterIsInstance<StreamChunk.Usage>().lastOrNull()?.usage

    private fun List<StreamChunk>.usageCount(): Int = filterIsInstance<StreamChunk.Usage>().size

    @Test
    fun `chat completions splits cached prompt and reasoning completion tokens`() = runBlocking<Unit> {
        gateway.respond(
            ScriptedResponse.sse(
                """
                data: {"id":"c1","choices":[{"delta":{"content":"ok"},"finish_reason":"stop"}],"usage":{"prompt_tokens":1000,"completion_tokens":200,"total_tokens":1200,"prompt_tokens_details":{"cached_tokens":600},"completion_tokens_details":{"reasoning_tokens":80}}}

                data: [DONE]

                """.trimIndent(),
            ),
        )
        val chunks = OpenAIProvider(gateway.client)
            .streamText(
                ProviderSetting.OpenAI(apiKey = "fixture", baseUrl = "https://api.openai.com/v1"),
                user,
                params("gpt-4o-mini"),
            )
            .collectChunks()

        val usage = chunks.usage()
        assertNotNull("必须下发 usage，否则账单无从计算", usage)
        assertEquals(1000, usage!!.promptTokens)
        assertEquals(200, usage.completionTokens)
        assertEquals(1200, usage.totalTokens)
        // 缓存读是 prompt 的一部分，单独记一份给折扣价，不能当额外输入再加一次
        assertEquals(600, usage.cachedTokens)
        // 推理是 completion 的子集：输出全价部分 = completion - reasoning
        assertEquals(80, usage.reasoningTokens)
        assertEquals(120, usage.completionTokens - usage.reasoningTokens)
        // OpenAI 不上报缓存写，保持 0，不臆造
        assertEquals(0, usage.cacheWriteTokens)
    }

    @Test
    fun `responses keeps cached and reasoning details on the completed event`() = runBlocking<Unit> {
        gateway.respond(
            ScriptedResponse.sse(
                """
                data: {"type":"response.output_text.delta","item_id":"i1","content_index":0,"delta":"ok"}

                data: {"type":"response.completed","response":{"id":"r1","model":"gpt-5","status":"completed","output":[],"usage":{"input_tokens":1000,"output_tokens":200,"total_tokens":1200,"input_tokens_details":{"cached_tokens":600},"output_tokens_details":{"reasoning_tokens":80}}}}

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
                user,
                params("gpt-5"),
            )
            .collectChunks()

        val usage = chunks.usage()
        assertNotNull("Responses 的 usage 在 response.completed 里", usage)
        assertEquals(1000, usage!!.promptTokens)
        assertEquals(200, usage.completionTokens)
        assertEquals(1200, usage.totalTokens)
        assertEquals(600, usage.cachedTokens)
        assertEquals(80, usage.reasoningTokens)
    }

    @Test
    fun `claude adds cache read and cache write to the prompt instead of billing input twice`() =
        runBlocking<Unit> {
            gateway.respond(
                ScriptedResponse.sse(
                    """
                    event: message_start
                    data: {"type":"message_start","message":{"id":"m1","model":"claude-sonnet-4","usage":{"input_tokens":10,"cache_read_input_tokens":30,"cache_creation_input_tokens":20,"output_tokens":1}}}

                    event: content_block_start
                    data: {"type":"content_block_start","index":0,"content_block":{"type":"text","id":"blk_0"}}

                    event: content_block_delta
                    data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"ok"}}

                    event: content_block_stop
                    data: {"type":"content_block_stop","index":0}

                    event: message_delta
                    data: {"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":50}}

                    event: message_stop
                    data: {"type":"message_stop"}

                    """.trimIndent(),
                ),
            )
            val chunks = ClaudeProvider(gateway.client)
                .streamText(
                    ProviderSetting.Claude(apiKey = "fixture", baseUrl = "https://api.anthropic.com/v1"),
                    user,
                    params("claude-sonnet-4"),
                )
                .collectChunks()

            val usage = chunks.usage()
            assertNotNull(usage)
            // Anthropic 的 input_tokens 不含缓存：完整输入 = 普通输入 + 缓存读 + 缓存写
            assertEquals(60, usage!!.promptTokens)
            // 缓存读 / 写各自单独记一份，好让计费按各自单价走；不能折进普通输入当全价
            assertEquals(30, usage.cachedTokens)
            assertEquals(20, usage.cacheWriteTokens)
            // 输入只被计一次：普通输入 10 不能再和缓存部分重复出现
            assertEquals(10, usage.promptTokens - usage.cachedTokens - usage.cacheWriteTokens)
            // message_delta 只有输出，合并后输入不能被 0 覆盖
            assertEquals(50, usage.completionTokens)
            assertEquals(110, usage.totalTokens)
            // Anthropic 不单独上报推理 token，保持 0（thinking 已含在 output_tokens 里）
            assertEquals(0, usage.reasoningTokens)
        }

    @Test
    fun `google folds thoughts into completion while keeping them separable`() = runBlocking<Unit> {
        gateway.respond(
            ScriptedResponse.sse(
                """
                data: {"candidates":[{"content":{"parts":[{"text":"ok"}]},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":1000,"candidatesTokenCount":200,"thoughtsTokenCount":80,"cachedContentTokenCount":600,"totalTokenCount":1280}}

                """.trimIndent(),
            ),
        )
        val chunks = GoogleProvider(gateway.client)
            .streamText(
                ProviderSetting.Google(
                    apiKey = "fixture",
                    baseUrl = "https://generativelanguage.googleapis.com/v1beta",
                ),
                user,
                params("gemini-2.5-flash"),
            )
            .collectChunks()

        val usage = chunks.usage()
        assertNotNull(usage)
        assertEquals(1000, usage!!.promptTokens)
        // candidatesTokenCount 不含 thoughts：合并后才是完整输出，否则推理 token 会漏计
        assertEquals(280, usage.completionTokens)
        assertEquals(1280, usage.totalTokens)
        assertEquals(600, usage.cachedTokens)
        // thoughtsTokenCount 单独拆出来给推理价，但不能再加到 completion 之外的和里
        assertEquals(80, usage.reasoningTokens)
        assertEquals(200, usage.completionTokens - usage.reasoningTokens)
    }

    @Test
    fun `google does not invent cache or reasoning numbers when the fields are absent`() =
        runBlocking<Unit> {
            gateway.respond(
                ScriptedResponse.sse(
                    """
                    data: {"candidates":[{"content":{"parts":[{"text":"ok"}]},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":12,"candidatesTokenCount":7,"totalTokenCount":19}}

                    """.trimIndent(),
                ),
            )
            val chunks = GoogleProvider(gateway.client)
                .streamText(
                    ProviderSetting.Google(
                        apiKey = "fixture",
                        baseUrl = "https://generativelanguage.googleapis.com/v1beta",
                    ),
                    user,
                    params("gemini-2.5-flash"),
                )
                .collectChunks()

            val usage = chunks.usage()
            assertNotNull(usage)
            assertEquals(12, usage!!.promptTokens)
            assertEquals(7, usage.completionTokens)
            assertEquals(19, usage.totalTokens)
            // 没上报就是 0：既不能凭空补一个猜测值，也不能把缺省的 0 当成"确有缓存命中"
            assertEquals(0, usage.cachedTokens)
            assertEquals(0, usage.reasoningTokens)
            assertEquals(0, usage.cacheWriteTokens)
        }

    @Test
    fun `claude streaming reports the usage split exactly once per stream`() = runBlocking<Unit> {
        // 同一段 usage 在 message_start 与 message_delta 各来一半：合并可以，重复累计不行
        gateway.respond(
            ScriptedResponse.sse(
                """
                event: message_start
                data: {"type":"message_start","message":{"id":"m2","model":"claude-sonnet-4","usage":{"input_tokens":10,"cache_read_input_tokens":30,"cache_creation_input_tokens":0,"output_tokens":1}}}

                event: message_delta
                data: {"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":5}}

                event: message_stop
                data: {"type":"message_stop"}

                """.trimIndent(),
            ),
        )
        val chunks = ClaudeProvider(gateway.client)
            .streamText(
                ProviderSetting.Claude(apiKey = "fixture", baseUrl = "https://api.anthropic.com/v1"),
                user,
                params("claude-sonnet-4"),
            )
            .collectChunks()

        assertEquals("输入只该记 10 + 30，不能因为两次快照就记成 80", 40, chunks.usage()!!.promptTokens)
        assertEquals(5, chunks.usage()!!.completionTokens)
        assertTrue("usage 事件数量应当有限：${chunks.usageCount()}", chunks.usageCount() <= 2)
    }

    @Test
    fun `non streaming claude keeps the same token split as streaming`() = runBlocking<Unit> {
        gateway.respond(
            ScriptedResponse.json(
                """
                {"id":"m3","model":"claude-sonnet-4","stop_reason":"end_turn",
                 "content":[{"type":"text","text":"ok"}],
                 "usage":{"input_tokens":10,"cache_read_input_tokens":30,"cache_creation_input_tokens":20,"output_tokens":50}}
                """.trimIndent(),
            ),
        )
        val result = ClaudeProvider(gateway.client).generateText(
            ProviderSetting.Claude(apiKey = "fixture", baseUrl = "https://api.anthropic.com/v1"),
            user,
            params("claude-sonnet-4"),
        )

        val usage = result.usage
        assertNotNull("非流式同样要给出 usage", usage)
        assertEquals("流式与非流式必须同一口径", 60, usage!!.promptTokens)
        assertEquals(50, usage.completionTokens)
        assertEquals(30, usage.cachedTokens)
        assertEquals(20, usage.cacheWriteTokens)
        assertEquals(110, usage.totalTokens)
    }

    @Test
    fun `non streaming google keeps the same token split as streaming`() = runBlocking<Unit> {
        gateway.respond(
            ScriptedResponse.json(
                """
                {"candidates":[{"content":{"parts":[{"text":"ok"}]},"finishReason":"STOP"}],
                 "usageMetadata":{"promptTokenCount":1000,"candidatesTokenCount":200,"thoughtsTokenCount":80,"cachedContentTokenCount":600,"totalTokenCount":1280}}
                """.trimIndent(),
            ),
        )
        val result = GoogleProvider(gateway.client).generateText(
            ProviderSetting.Google(
                apiKey = "fixture",
                baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            ),
            user,
            params("gemini-2.5-flash"),
        )

        val usage = result.usage
        assertNotNull(usage)
        assertEquals(1000, usage!!.promptTokens)
        assertEquals("推理 token 必须并进输出而不是另立一列丢给账单", 280, usage.completionTokens)
        assertEquals(80, usage.reasoningTokens)
        assertEquals(600, usage.cachedTokens)
        assertEquals(1280, usage.totalTokens)
    }
}
