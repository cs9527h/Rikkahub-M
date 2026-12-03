package me.rerere.ai.provider

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.rerere.ai.agent.isRetryableFailure
import me.rerere.ai.provider.mock.MockProviderGateway
import me.rerere.ai.provider.mock.ScriptedResponse
import me.rerere.ai.provider.providers.claude.ClaudeProvider
import me.rerere.ai.provider.providers.google.GoogleProvider
import me.rerere.ai.provider.providers.openai.OpenAIProvider
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.util.httpStatus
import me.rerere.ai.util.retryAfterHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import kotlin.time.Duration.Companion.seconds

/**
 * RM-031 协议矩阵（三）：**错误分类**。
 *
 * 这里关心的问题只有一个：一个真实的 HTTP 响应（状态码、`Retry-After`、错误体、连接中断）
 * 最后会变成哪种异常，重试策略能不能判断。已有的 `RetryTest` 用构造出来的异常测策略本身，
 * 不覆盖「响应 → 异常」这一层：状态码有没有挂上去、错误体解析失败会不会把状态码一起丢掉、
 * 四个协议是否一致，只有真的走一遍 OkHttp 才能验证。
 */
class ProviderFailureMatrixTest {

    private val gateway = MockProviderGateway()

    private enum class Protocol { CHAT, RESPONSES, CLAUDE, GOOGLE }

    private fun model(id: String) = Model(modelId = id, displayName = id)

    private fun params(id: String) = TextGenerationParams(
        model = model(id),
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

    private fun failureOf(protocol: Protocol, script: ScriptedResponse): Throwable? {
        gateway.respond(script)
        return runCatching {
            runBlocking {
                withTimeout(10_000) { flowFor(protocol).toList() }
            }
        }.exceptionOrNull()
    }

    private fun errorBody(message: String) =
        """{"error":{"message":"$message","type":"invalid_request_error"}}"""

    @Test
    fun `401 keeps the status and the provider message and is not retried`() {
        val failure = failureOf(
            Protocol.CHAT,
            ScriptedResponse.json(errorBody("Incorrect API key provided"), code = 401),
        )
        assertNotNull("401 必须抛出", failure)
        assertEquals(401, failure!!.httpStatus())
        assertFalse("鉴权失败不该重试", isRetryableFailure(failure))
        assertTrue(
            "错误消息要保留服务端原文：${failure.message}",
            failure.message.orEmpty().contains("Incorrect API key provided"),
        )
    }

    @Test
    fun `404 keeps the status so the caller can tell model missing from auth failure`() {
        val failure = failureOf(
            Protocol.CLAUDE,
            ScriptedResponse.json(errorBody("model: claude-404 not found"), code = 404),
        )
        assertNotNull(failure)
        assertEquals(404, failure!!.httpStatus())
        assertFalse(isRetryableFailure(failure))
    }

    @Test
    fun `429 carries retry-after and stays retryable`() {
        val failure = failureOf(
            Protocol.CHAT,
            ScriptedResponse.json(
                errorBody("Rate limit reached"),
                code = 429,
                headers = listOf("Retry-After" to "7"),
            ),
        )
        assertNotNull(failure)
        assertEquals(429, failure!!.httpStatus())
        assertTrue("限流应当重试", isRetryableFailure(failure))
        assertEquals(7.seconds, failure.retryAfterHint())
    }

    @Test
    fun `5xx stays retryable`() {
        listOf(500, 502, 503).forEach { code ->
            val failure = failureOf(Protocol.GOOGLE, ScriptedResponse.json(errorBody("upstream down"), code = code))
            assertNotNull("$code 必须抛出", failure)
            assertEquals(code, failure!!.httpStatus())
            assertTrue("$code 应当重试", isRetryableFailure(failure))
        }
    }

    @Test
    fun `html error page keeps the status instead of failing to parse`() {
        // 网关返回 HTML（或纯文本）错误页时，错误体解析必须失败得干净，状态码不能跟着丢
        val failure = failureOf(
            Protocol.CHAT,
            ScriptedResponse.text("<html><body>503 Service Unavailable</body></html>", code = 503),
        )
        assertNotNull(failure)
        assertEquals(503, failure!!.httpStatus())
        assertTrue(isRetryableFailure(failure))
    }

    @Test
    fun `connection timeout has no status and is retried as a network fault`() {
        val failure = failureOf(
            Protocol.CHAT,
            ScriptedResponse.failing(SocketTimeoutException("timeout")),
        )
        assertNotNull("超时必须抛出", failure)
        assertNull("连接层失败没有状态码", failure!!.httpStatus())
        assertTrue("超时属于网络故障", failure is IOException)
        assertTrue("超时应当重试", isRetryableFailure(failure))
    }

    @Test
    fun `a non sse content type fails instead of producing an empty reply`() {
        // 中转把错误包成 200 + application/json 是常见故障；不能当成「模型回了空内容」
        val failure = failureOf(
            Protocol.CHAT,
            ScriptedResponse.json("""{"error":{"message":"invalid api key"}}""", code = 200),
        )
        assertNotNull("非事件流响应必须报错", failure)
        assertTrue(
            "要报的是内容类型错误，而不是用例自身超时：${failure?.javaClass?.simpleName}",
            failure !is kotlinx.coroutines.TimeoutCancellationException,
        )
    }

    @Test
    fun `all four protocols classify the same status the same way`() {
        val expectations = listOf(
            401 to false,
            404 to false,
            408 to true,
            429 to true,
            500 to true,
            503 to true,
        )
        Protocol.entries.forEach { protocol ->
            expectations.forEach { (code, retryable) ->
                val failure = failureOf(
                    protocol,
                    ScriptedResponse.json(errorBody("status $code"), code = code),
                )
                assertNotNull("$protocol $code 必须抛出", failure)
                assertEquals("$protocol $code 状态码丢失", code, failure!!.httpStatus())
                assertEquals("$protocol $code 重试判断不一致", retryable, isRetryableFailure(failure))
            }
        }
    }

    @Test
    fun `zero quota 429 is recognised on the shared streaming failure path`() {
        // RM-027 定的规则：`Requests per Minute (actual/limit): 0/0` 是账号没开通，不是"稍后重试就好"。
        // 这个判定此前只接在 Responses 的流式路径和非流式路径上，Chat Completions / Claude / Google
        // 的流式请求会白等三次退避。
        listOf(Protocol.CHAT, Protocol.CLAUDE, Protocol.GOOGLE, Protocol.RESPONSES).forEach { protocol ->
            val failure = failureOf(
                protocol,
                ScriptedResponse.json(
                    """{"error":{"message":"Requests per Minute (actual/limit): 0/0"}}""",
                    code = 429,
                ),
            )
            assertNotNull("$protocol 的 429 必须抛出", failure)
            assertFalse(
                "$protocol 的额度 0/0 不该重试",
                isRetryableFailure(failure!!),
            )
            assertTrue(
                "$protocol 应当说明是额度问题而不是网络问题：${failure?.message}",
                failure?.message.orEmpty().contains("额度"),
            )
        }
    }

    @Test
    fun `normal 429 keeps its rate limit message when it is not an entitlement problem`() {
        val failure = failureOf(
            Protocol.CLAUDE,
            ScriptedResponse.json(errorBody("Number of requests exceeded your rate limit"), code = 429),
        )
        assertNotNull(failure)
        assertEquals(429, failure!!.httpStatus())
        assertTrue(
            "普通限流要保留原文：${failure.message}",
            failure.message.orEmpty().contains("Number of requests exceeded your rate limit"),
        )
    }
}
