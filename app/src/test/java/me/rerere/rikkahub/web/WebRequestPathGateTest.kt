package me.rerere.rikkahub.web

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * RM-067：请求目标闸在**真实 Ktor 管线**里的行为。
 *
 * 为什么必须在 Ktor 里跑：静态前端由 `staticResources(..., singlePageApplication())` 托管，
 * 未命中任何路由的请求会被回退分支接住并回 `200 + index.html`。所以「穿越请求被拒绝」不能只看纯函数，
 * 还要证明它在 `Plugins` 阶段就已经结束管线，走不到回退分支。
 *
 * 这里用一个「任何路径都回 SPA 内容」的兜底路由模拟回退分支：闸失效时它会返回 200，
 * 断言就会失败，不会出现「测了个寂寞」。
 */
class WebRequestPathGateTest {

    private fun ApplicationTestBuilder.gatedApp() {
        application {
            installWebRequestPathGuard()
            routing {
                // 模拟 singlePageApplication() 的兜底分支：任何未知路径都回 SPA 内容。
                get("/") { call.respondText("SPA") }
                get("{...}") { call.respondText("SPA") }
            }
        }
    }

    @Test
    fun `traversal shaped request targets are rejected before the spa fallback`() = testApplication {
        gatedApp()
        listOf(
            "/upload/%2e%2e/%2e%2e/datastore/settings.json",
            "/%2E%2E/datastore/settings.json",
            "/upload%2f%2e%2e%2fdatastore%2fsettings.json",
            "/upload/%252e%252e/%252e%252e/datastore/settings.json",
            "/a%5c..%5cb",
        ).forEach { target ->
            val response = client.get(target)
            assertEquals("$target 必须在路由前被拒绝", HttpStatusCode.BadRequest, response.status)
            assertEquals("Bad Request", response.bodyAsText())
        }
    }

    @Test
    fun `normal paths still reach routing`() = testApplication {
        gatedApp()
        listOf("/", "/index.html", "/settings", "/api/files/path/upload/a..b.png").forEach { target ->
            val response = client.get(target)
            assertEquals("$target 不该被拦", HttpStatusCode.OK, response.status)
            assertEquals("SPA", response.bodyAsText())
        }
    }

    @Test
    fun `concurrent mixed requests keep their own status`() = testApplication {
        gatedApp()
        val allowed = listOf("/", "/index.html", "/api/files/path/upload/photo.png")
        val hostile = listOf(
            "/upload/%2e%2e/datastore/settings.json",
            "/upload/%252e%252e/%252e%252e/datastore/settings.json",
            "/a%5c..%5cb",
        )
        coroutineScope {
            val requests = (1..60).flatMap { round ->
                allowed.map { path -> async { path to client.get(path).status } } +
                    hostile.map { path -> async { path to client.get(path).status } }
            }
            requests.awaitAll().forEach { (path, status) ->
                val expected = if (path in hostile) HttpStatusCode.BadRequest else HttpStatusCode.OK
                assertEquals("并发下 $path 的状态被污染", expected, status)
            }
        }
    }
}
