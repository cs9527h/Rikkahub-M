package me.rerere.ai.provider

import kotlinx.coroutines.runBlocking
import me.rerere.ai.agent.isRetryableFailure
import me.rerere.ai.provider.mock.MockProviderGateway
import me.rerere.ai.provider.mock.ScriptedResponse
import me.rerere.ai.provider.providers.claude.ClaudeProvider
import me.rerere.ai.provider.providers.google.GoogleProvider
import me.rerere.ai.provider.providers.openai.OpenAIProvider
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.util.httpStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 非流式 `generateText` 的错误分类回归。
 *
 * 流式路径早已按状态码分类（见 [ProviderFailureMatrixTest]）；非流式路径此前只抛一个把状态码
 * 拼进纯文本消息的普通 `Exception`：[Throwable.httpStatus] 读不到，重试策略既不会把 5xx/429
 * 当网络故障重试，也无法在 4xx 之间区分鉴权失败与模型不存在。这里从真实 Provider 入口走一遍
 * 真实 OkHttp，只把网络换成本地拦截器。
 */
class NonStreamFailureClassificationTest {

    private val gateway = MockProviderGateway()

    private fun params(id: String) = TextGenerationParams(
        model = Model(modelId = id, displayName = id),
        maxTokens = 256,
        sessionId = "fixed-session",
        privateRequest = true,
    )

    private val user = listOf(UIMessage.user("你好"))

    private fun chatFailure(code: Int, body: String): Throwable? = runBlocking {
        gateway.respond(ScriptedResponse.json(body, code = code))
        runCatching {
            OpenAIProvider(gateway.client).generateText(
                ProviderSetting.OpenAI(apiKey = "fixture", baseUrl = "https://api.openai.com/v1"),
                user,
                params("gpt-4o-mini"),
            )
        }.exceptionOrNull()
    }

    private fun responsesFailure(code: Int, body: String): Throwable? = runBlocking {
        gateway.respond(ScriptedResponse.json(body, code = code))
        runCatching {
            OpenAIProvider(gateway.client).generateText(
                ProviderSetting.OpenAI(
                    apiKey = "fixture",
                    baseUrl = "https://api.openai.com/v1",
                    useResponseApi = true,
                ),
                user,
                params("gpt-5"),
            )
        }.exceptionOrNull()
    }

    private fun claudeFailure(code: Int, body: String): Throwable? = runBlocking {
        gateway.respond(ScriptedResponse.json(body, code = code))
        runCatching {
            ClaudeProvider(gateway.client).generateText(
                ProviderSetting.Claude(apiKey = "fixture", baseUrl = "https://api.anthropic.com/v1"),
                user,
                params("claude-sonnet-4"),
            )
        }.exceptionOrNull()
    }

    private fun googleFailure(code: Int, body: String): Throwable? = runBlocking {
        gateway.respond(ScriptedResponse.json(body, code = code))
        runCatching {
            GoogleProvider(gateway.client).generateText(
                ProviderSetting.Google(
                    apiKey = "fixture",
                    baseUrl = "https://generativelanguage.googleapis.com/v1beta",
                ),
                user,
                params("gemini-2.5-flash"),
            )
        }.exceptionOrNull()
    }

    private fun errorBody(message: String) =
        """{"error":{"message":"$message","type":"invalid_request_error"}}"""

    @Test
    fun `non stream 5xx keeps the status and stays retryable on every protocol`() {
        listOf(
            ::chatFailure,
            ::responsesFailure,
            ::claudeFailure,
            ::googleFailure,
        ).forEach { failureOf ->
            val failure = failureOf(500, errorBody("upstream down"))
            assertNotNull("500 必须抛出", failure)
            assertEquals(500, failure!!.httpStatus())
            assertTrue("5xx 应当重试", isRetryableFailure(failure))
        }
    }

    @Test
    fun `non stream 401 keeps the status and is not retried`() {
        listOf(
            ::chatFailure,
            ::responsesFailure,
            ::claudeFailure,
            ::googleFailure,
        ).forEach { failureOf ->
            val failure = failureOf(401, errorBody("Incorrect API key provided"))
            assertNotNull(failure)
            assertEquals(401, failure!!.httpStatus())
            assertFalse("鉴权失败不该重试", isRetryableFailure(failure))
        }
    }

    @Test
    fun `non stream 429 carries the status and stays retryable`() {
        val failure = chatFailure(429, errorBody("Rate limit reached"))
        assertNotNull(failure)
        assertEquals(429, failure!!.httpStatus())
        assertTrue("普通限流应当重试", isRetryableFailure(failure))
    }

    @Test
    fun `non stream html error page keeps the status instead of dropping it`() {
        gateway.respond(
            ScriptedResponse.text("<html><body>503 Service Unavailable</body></html>", code = 503),
        )
        val failure = runBlocking {
            runCatching {
                ClaudeProvider(gateway.client).generateText(
                    ProviderSetting.Claude(apiKey = "fixture", baseUrl = "https://api.anthropic.com/v1"),
                    user,
                    params("claude-sonnet-4"),
                )
            }.exceptionOrNull()
        }
        assertNotNull(failure)
        assertEquals(503, failure!!.httpStatus())
        assertTrue(isRetryableFailure(failure))
    }

    @Test
    fun `non stream model-not-found keeps the machine readable code and drops provider prose`() {
        gateway.respond(
            ScriptedResponse.text(
                """{"error":{"code":"model_not_found","message":"SYNTHETIC-PRIVATE-RESPONSE"}}""",
                code = 404,
            ),
        )
        val failure = runBlocking {
            runCatching {
                OpenAIProvider(gateway.client).generateText(
                    ProviderSetting.OpenAI(apiKey = "SYNTHETIC-CREDENTIAL", baseUrl = "https://probe.example.invalid/v1"),
                    user,
                    params("synthetic-model"),
                )
            }.exceptionOrNull()
        }
        assertNotNull(failure)
        assertEquals(404, failure!!.httpStatus())
        val text = generateSequence(failure) { it.cause }
            .joinToString(" | ") { it.message.orEmpty() }
        assertTrue("机读 code 必须保留，模型不存在才能被单独归类：$text", text.contains("model_not_found"))
        assertFalse("供应商自由文本不许进异常：$text", text.contains("SYNTHETIC-PRIVATE-RESPONSE"))
        assertFalse("凭据不许进异常：$text", text.contains("SYNTHETIC-CREDENTIAL"))
    }
}
