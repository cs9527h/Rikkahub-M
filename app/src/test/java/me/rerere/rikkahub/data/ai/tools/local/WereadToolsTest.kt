package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.coroutines.runBlocking
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

/**
 * 微信读书官方 Agent API 的接入契约。
 *
 * 三条硬要求（对应预制扩展 E 组）：
 * - 没填 Key 时**不装配任何工具**，未授权工具不得占 system 前缀的 token；
 * - 失败必须落到固定错误码（401/403、429、4xx、5xx、超时、网络），不能只回一个 "network"；
 * - 任何回包都不得带出用户的 Key 或异常原文（异常 message 里可能夹着请求地址）。
 */
class WereadToolsTest {

    @Test
    fun `no tools are assembled without a key`() {
        assertTrue("未填 Key 时不得装配任何微信读书工具", buildWereadTools { "" }.isEmpty())
        assertTrue(buildWereadTools { "   " }.isEmpty())
    }

    @Test
    fun `tools appear only with a key and never embed it`() {
        val secret = "wrk-very-secret-123"
        val tools = buildWereadTools { secret }
        assertTrue(tools.isNotEmpty())
        tools.forEach { tool ->
            assertFalse("工具描述不得包含 Key", tool.description.contains(secret))
            assertFalse("工具参数不得包含 Key", tool.parameters().toString().contains(secret))
            assertFalse("系统提示不得包含 Key", tool.systemPrompt(Model(), emptyList<UIMessage>()).contains(secret))
        }
    }

    @Test
    fun `blank key never triggers a request and never echoes a key`() = runBlocking {
        val body = callWeread(apiKey = "", apiName = "/shelf/sync", params = emptyMap())
        assertTrue("必须返回可操作的固定错误码", body.contains("\"error\":\"no_api_key\""))
        // 提示语本身会写「wrk- 开头」，所以只禁止真实形态的 Key 片段，而不是禁止 "wrk-"
        assertFalse("回包里不能出现 Key 片段", Regex("wrk-[A-Za-z0-9_-]{8,}").containsMatchIn(body))
        assertFalse("回包里不能出现 Authorization 头", body.contains("Bearer"))
    }

    @Test
    fun `http status maps to fixed error codes`() {
        assertEquals(WereadError.UNAUTHORIZED, classifyWereadStatus(401))
        assertEquals(WereadError.UNAUTHORIZED, classifyWereadStatus(403))
        assertEquals(WereadError.RATE_LIMITED, classifyWereadStatus(429))
        assertEquals(WereadError.BAD_REQUEST, classifyWereadStatus(400))
        assertEquals(WereadError.SERVER, classifyWereadStatus(503))
        assertEquals(WereadError.BAD_RESPONSE, classifyWereadStatus(302))
    }

    @Test
    fun `failures distinguish timeout from network`() {
        assertEquals(WereadError.TIMEOUT, classifyWereadFailure(SocketTimeoutException("timeout")))
        assertEquals(
            "cause 链上的超时也要认出来",
            WereadError.TIMEOUT,
            classifyWereadFailure(RuntimeException("wrapper", SocketTimeoutException("timeout"))),
        )
        assertEquals(WereadError.NETWORK, classifyWereadFailure(java.net.ConnectException("refused")))
        assertEquals(WereadError.NETWORK, classifyWereadFailure(IllegalStateException("boom")))
    }

    @Test
    fun `error json is code plus guidance only`() {
        val unauthorized = wereadErrorJson(WereadError.UNAUTHORIZED, WEREAD_UNAUTHORIZED_MESSAGE)
        assertTrue(unauthorized.contains("\"error\":\"unauthorized\""))
        assertTrue("401 必须给出重填 Key 的动作提示", unauthorized.contains("WEREAD_API_KEY"))
        assertFalse("不得夹带异常原文/地址", unauthorized.contains("http"))
    }
}
