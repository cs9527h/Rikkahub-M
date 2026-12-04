package me.rerere.oauth

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class OAuthLoopbackCallbackServerTest {
    private val httpClient = OkHttpClient()

    @Test
    fun `callback is delivered only to matching state`() = runBlocking {
        val server = OAuthLoopbackCallbackServer()
        val session = server.openSession("expected-state")
        try {
            assertTrue(session.redirectUri.startsWith("http://localhost:"))
            execute("${connectUri(session.redirectUri)}?code=wrong-code&state=wrong-state").use { response ->
                assertEquals(400, response.code)
            }

            val callbackAndClose = async(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
                session.awaitCallback(10.seconds).also { session.close() }
            }
            withContext(Dispatchers.IO) {
                execute("${connectUri(session.redirectUri)}?code=auth-code&state=expected-state").use { response ->
                    assertEquals(200, response.code)
                    assertTrue(response.body.string().contains("Authorization complete"))
                }
            }

            val callback = callbackAndClose.await()
            assertEquals("auth-code", callback?.code)
            assertEquals("expected-state", callback?.state)
            assertFalse(callback?.error != null)
        } finally {
            session.close()
        }
    }

    /**
     * 服务器只绑定 IPv4 回环（LOOPBACK_HOST = 127.0.0.1），而 redirect URI 故意用 `localhost`
     * （主实现注释：部分 WAF 会拦请求体里带 IPv4 主机的 URL）。在 localhost 解析到 IPv6 或 DNS
     * 抖动的主机上两者连不上——master CI 上出现过 java.net.ConnectException。
     * 因此测试按实际绑定地址连接，redirect URI 的形态仍单独断言，不放宽任何断言。
     */
    private fun connectUri(redirectUri: String) = redirectUri.replace("//localhost:", "//127.0.0.1:")

    private fun execute(url: String) = httpClient.newCall(
        Request.Builder()
            .url(url)
            .build()
    ).execute()
}
