package me.rerere.rikkahub.web

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.options
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * RM-067：Web 服务的响应头与跨源边界。
 *
 * 这些用例真正启动一个 Ktor 应用（testApplication），请求走完整的插件链，而不是只断言常量。
 * 背景是 `webServerJwtEnabled` 默认关闭、服务默认绑定 0.0.0.0：如果没有 frame-ancestors，
 * 局域网内任意网页都能把本机 Web UI 放进 iframe，诱使用户替它点“删除会话”“发送消息”。
 */
class WebSecurityHeadersTest {

    private fun io.ktor.server.testing.ApplicationTestBuilder.probeApp(port: Int = 8080) {
        application {
            installRikkaHubWebRuntime(port = port, serveStatic = false) {
                routing {
                    get("/probe") {
                        call.respondText("ok")
                    }
                }
            }
        }
    }

    @Test
    fun `every response denies framing and mime sniffing`() = testApplication {
        probeApp()
        val response = client.get("/probe")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("DENY", response.headers["X-Frame-Options"])
        assertEquals("nosniff", response.headers["X-Content-Type-Options"])
        assertEquals("frame-ancestors 'none'", response.headers["Content-Security-Policy"])
        assertEquals("no-referrer", response.headers["Referrer-Policy"])
    }

    @Test
    fun `an external origin gets no cors grant`() = testApplication {
        probeApp()
        val response = client.get("/probe") {
            header(HttpHeaders.Origin, "https://evil.example")
        }
        // Ktor CORS 对未放行来源直接 403；关键是既不放行，也不回任何 ACAO
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertNull("外部站点不得获得跨源读取权限", response.headers[HttpHeaders.AccessControlAllowOrigin])
    }

    @Test
    fun `an external origin cannot pass the preflight`() = testApplication {
        probeApp()
        val response = client.options("/probe") {
            header(HttpHeaders.Origin, "https://evil.example")
            header(HttpHeaders.AccessControlRequestMethod, "POST")
            header(HttpHeaders.AccessControlRequestHeaders, "Content-Type")
        }
        assertNull("外部站点的预检不得被放行", response.headers[HttpHeaders.AccessControlAllowOrigin])
    }

    @Test
    fun `loopback origin stays allowed for local debugging`() = testApplication {
        probeApp()
        val response = client.get("/probe") {
            header(HttpHeaders.Origin, "http://127.0.0.1:8080")
        }
        assertEquals(
            "本机回环调试来源保持原行为",
            "http://127.0.0.1:8080",
            response.headers[HttpHeaders.AccessControlAllowOrigin],
        )
    }
}
