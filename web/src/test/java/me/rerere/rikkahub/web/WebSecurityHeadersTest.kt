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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-067：Web 服务的响应头与跨源边界。
 *
 * 两层断言：
 * - `testApplication` 真起一个 Ktor 应用，请求走完整插件链，验证头真的出现在响应里；
 * - 纯函数层钉住「哪个路径给哪套 CSP」，避免以后改路径判断时静默放宽。
 *
 * 背景是 `webServerJwtEnabled` 默认关闭、服务默认绑定 0.0.0.0：如果没有 frame-ancestors，
 * 局域网内任意网页都能把本机 Web UI 放进 iframe，诱使用户替它点“删除会话”“发送消息”。
 */
class WebSecurityHeadersTest {

    private fun headers(path: String) = WebSecurityHeaders.headersFor(path).toMap()

    @Test
    fun `api paths get the strict policy`() {
        listOf("/api", "/api/", "/api/files/upload", "/api/events").forEach { path ->
            assertTrue("$path 属于 API", WebSecurityHeaders.isApiPath(path))
            assertEquals(WebSecurityHeaders.CSP_API, WebSecurityHeaders.cspFor(path))
        }
    }

    @Test
    fun `app shell keeps a script friendly policy`() {
        listOf("/", "/index.html", "/assets/index-abc.js", "/settings").forEach { path ->
            assertFalse("$path 不是 API", WebSecurityHeaders.isApiPath(path))
            assertEquals(WebSecurityHeaders.CSP_APP_SHELL, WebSecurityHeaders.cspFor(path))
        }
        // 前端壳不能收紧脚本源：React Router 产物里有内联 hydration 脚本，写死 script-src 会把界面打死
        assertFalse(WebSecurityHeaders.CSP_APP_SHELL.contains("script-src"))
        assertTrue(WebSecurityHeaders.CSP_APP_SHELL.contains("frame-ancestors 'none'"))
    }

    @Test
    fun `lookalike paths are not treated as api`() {
        // `/apiary` 之类不能被当成 API 前缀
        assertFalse(WebSecurityHeaders.isApiPath("/apiary"))
        assertFalse(WebSecurityHeaders.isApiPath("/apix/files"))
    }

    @Test
    fun `every response carries the baseline headers`() {
        listOf("/", "/api/files/path/upload/a.png").forEach { path ->
            val values = headers(path)
            assertEquals("nosniff", values["X-Content-Type-Options"])
            assertEquals("no-referrer", values["Referrer-Policy"])
            assertEquals("DENY", values["X-Frame-Options"])
            assertEquals(WebSecurityHeaders.cspFor(path), values["Content-Security-Policy"])
        }
    }

    @Test
    fun `header list has no duplicates`() {
        val names = WebSecurityHeaders.headersFor("/api").map { it.first }
        assertEquals(names.size, names.toSet().size)
    }

    private fun io.ktor.server.testing.ApplicationTestBuilder.probeApp(port: Int = 8080) {
        application {
            installRikkaHubWebRuntime(port = port, serveStatic = false) {
                routing {
                    get("/probe") {
                        call.respondText("ok")
                    }
                    get("/api/probe") {
                        call.respondText("{}")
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
        assertEquals("no-referrer", response.headers["Referrer-Policy"])
        // 前端壳保持脚本可用：CSP 只加与执行能力无关的指令
        assertEquals(WebSecurityHeaders.CSP_APP_SHELL, response.headers["Content-Security-Policy"])
        assertFalse(WebSecurityHeaders.CSP_APP_SHELL.contains("script-src"))
    }

    @Test
    fun `api responses get the locked down policy`() = testApplication {
        probeApp()
        val response = client.get("/api/probe")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(WebSecurityHeaders.CSP_API, response.headers["Content-Security-Policy"])
        assertEquals("DENY", response.headers["X-Frame-Options"])
        assertEquals("nosniff", response.headers["X-Content-Type-Options"])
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
