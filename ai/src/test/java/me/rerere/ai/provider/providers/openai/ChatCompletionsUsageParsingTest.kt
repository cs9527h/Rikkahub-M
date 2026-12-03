package me.rerere.ai.provider.providers.openai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.util.KeyRoulette
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for ChatCompletionsAPI token usage parsing.
 */
class ChatCompletionsUsageParsingTest {

    private lateinit var api: ChatCompletionsAPI

    @Before
    fun setUp() {
        api = ChatCompletionsAPI(OkHttpClient(), KeyRoulette.default())
    }

    // Helper to invoke private parseTokenUsage via reflection
    private fun parseTokenUsage(usage: JsonObject): TokenUsage? {
        val method = ChatCompletionsAPI::class.java.getDeclaredMethod(
            "parseTokenUsage",
            JsonObject::class.java
        )
        method.isAccessible = true
        return method.invoke(api, usage) as TokenUsage?
    }

    // #1576: cached tokens 按 provider 方言兜底解析
    @Test
    fun `cached tokens fall back across provider dialects`() {
        fun usage(jsonStr: String) = parseTokenUsage(Json.parseToJsonElement(jsonStr).jsonObject)

        // OpenAI 官方嵌套格式
        assertEquals(
            12,
            usage("""{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2,"prompt_tokens_details":{"cached_tokens":12}}""")?.cachedTokens
        )
        // Moonshot 顶层 cached_tokens
        assertEquals(
            7,
            usage("""{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2,"cached_tokens":7}""")?.cachedTokens
        )
        // DeepSeek 顶层 prompt_cache_hit_tokens
        assertEquals(
            5,
            usage("""{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2,"prompt_cache_hit_tokens":5,"prompt_cache_miss_tokens":3}""")?.cachedTokens
        )
        // 嵌套字段优先于顶层兜底
        assertEquals(
            12,
            usage("""{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2,"prompt_tokens_details":{"cached_tokens":12},"cached_tokens":7}""")?.cachedTokens
        )
        // 都没有时为 0
        assertEquals(
            0,
            usage("""{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}""")?.cachedTokens
        )
    }

    // 推理 Token 是 completion 的子集：OpenAI/DeepSeek 放在 completion_tokens_details，
    // 少数兼容实现放在顶层；超过 completion 时截断，保证计费不会重复
    @Test
    fun `reasoning tokens are parsed as a subset of completion`() {
        fun usage(jsonStr: String) = parseTokenUsage(Json.parseToJsonElement(jsonStr).jsonObject)

        assertEquals(
            300,
            usage(
                """{"prompt_tokens":10,"completion_tokens":500,"total_tokens":510,""" +
                    """"completion_tokens_details":{"reasoning_tokens":300}}""",
            )?.reasoningTokens,
        )
        assertEquals(
            120,
            usage("""{"prompt_tokens":10,"completion_tokens":500,"total_tokens":510,"reasoning_tokens":120}""")
                ?.reasoningTokens,
        )
        // 没有拆分字段的普通模型记 0，而不是猜一个比例
        assertEquals(
            0,
            usage("""{"prompt_tokens":10,"completion_tokens":500,"total_tokens":510}""")?.reasoningTokens,
        )
        // 异常数据（推理比 completion 还大）按 completion 截断
        assertEquals(
            500,
            usage(
                """{"prompt_tokens":10,"completion_tokens":500,"total_tokens":510,""" +
                    """"completion_tokens_details":{"reasoning_tokens":900}}""",
            )?.reasoningTokens,
        )
    }
}
