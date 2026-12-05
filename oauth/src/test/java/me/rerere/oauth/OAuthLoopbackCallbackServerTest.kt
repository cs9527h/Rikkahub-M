package me.rerere.oauth

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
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
            // 服务器只绑 127.0.0.1：请求直接打到绑定地址，避免 `localhost` 先解析到 ::1 时整次连接被拒。
            execute(callbackUrl(session, "code=wrong-code&state=wrong-state")).use { response ->
                assertEquals(400, response.code)
            }

            // UNDISPATCHED：保证请求发出去之前等待者已经在收集，避免偶发的「回调先到、无人接」
            val callbackAndClose = async(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
                session.awaitCallback(10.seconds).also { session.close() }
            }
            withContext(Dispatchers.IO) {
                execute(callbackUrl(session, "code=auth-code&state=expected-state")).use { response ->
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
     * 浏览器可能先解析 `localhost` 到 ::1；只绑 IPv4 时这条路径会被直接拒绝。
     * 这里在支持 IPv6 回环的环境里验证同一个端口也能收到回调。
     */
    @Test
    fun `ipv6 loopback reaches the same callback`() = runBlocking {
        val server = OAuthLoopbackCallbackServer()
        val session = server.openSession("v6-state")
        try {
            val port = session.redirectUri.substringAfter("localhost:").substringBefore("/")
            val v6Ready = runCatching {
                java.net.Socket().use { it.connect(java.net.InetSocketAddress("::1", port.toInt()), 500) }
            }.isSuccess
            if (!v6Ready) return@runBlocking // 设备没有 IPv6 回环时跳过，不当作失败

            val callbackAndClose = async(Dispatchers.IO) {
                session.awaitCallback(10.seconds).also { session.close() }
            }
            withContext(Dispatchers.IO) {
                execute("http://[::1]:$port/oauth/callback?code=v6-code&state=v6-state").use { response ->
                    assertEquals(200, response.code)
                }
            }
            assertEquals("v6-code", callbackAndClose.await()?.code)
        } finally {
            session.close()
        }
    }

    private fun callbackUrl(session: OAuthLoopbackCallbackSession, query: String): String =
        session.redirectUri.replaceFirst("localhost", "127.0.0.1") + "?" + query

    /**
     * CIO 的 `startSuspend(wait = false)` 返回后端口已经绑定，但极慢的 CI 上仍可能有一小段
     * 内核还没开始 accept 的窗口（表现为 ConnectException）。这里只在连接被拒时短暂重试，
     * HTTP 层错误照常断言，不放宽任何状态码。
     */
    private fun execute(url: String): Response {
        var last: ConnectException? = null
        val startedAt = System.nanoTime()
        // 窗口 15s：CI 上真的出现过 1s 窗口内一直 Connection refused 的情况（run 47500821574），
        // 说明不是「差几十毫秒」而是 accept 线程启动明显滞后。这里只放宽等待，不放宽任何状态码断言。
        repeat(60) {
            try {
                return executeOnce(url)
            } catch (e: ConnectException) {
                last = e
                Thread.sleep(250)
            } catch (e: IOException) {
                throw e
            }
        }
        val waitedMs = (System.nanoTime() - startedAt) / 1_000_000
        throw ConnectException("${last?.message}（已重试 60 次，共等待 ${waitedMs}ms）：$url")
    }

    private fun executeOnce(url: String) = httpClient.newCall(
        Request.Builder()
            .url(url)
            .build()
    ).execute()
}
