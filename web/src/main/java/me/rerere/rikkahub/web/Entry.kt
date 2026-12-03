package me.rerere.rikkahub.web

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.server.application.Application
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.http.content.singlePageApplication
import io.ktor.server.http.content.staticResources
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.defaultheaders.DefaultHeaders
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.routing.routing
import io.ktor.server.sse.SSE

/**
 * 按路径补安全头。
 *
 * `DefaultHeaders` 只能给固定值，而 API 与前端壳需要不同的 CSP：API 只回数据，可以用
 * `default-src 'none'` 锁死；前端壳要跑 React Router 产物与 esm.sh 上的 Mermaid，收紧
 * `script-src` 会直接打死界面，所以壳子只保留与执行能力无关的 `frame-ancestors`/`object-src`/`base-uri`。
 *
 * 插件在 `Call` 之前的 `Plugins` 阶段写入，`DefaultHeaders` 随后看到头已存在就不再覆盖，
 * 因此每个响应只有一份 CSP，不会出现两条策略互相收紧到不可用的情形。
 */
private val webSecurityHeadersPlugin = createApplicationPlugin("WebSecurityHeaders") {
    onCall { call ->
        WebSecurityHeaders.headersFor(call.request.path()).forEach { (name, value) ->
            if (!call.response.headers.contains(name)) {
                call.response.header(name, value)
            }
        }
    }
}

/**
 * Web 运行时的统一装配。抽出来是为了让安全头与 CORS 规则能在 JVM 测试里用 Ktor
 * `testApplication` 真实走一遍，而不是只断言常量。
 *
 * 安全头固定在这里，API、静态页面和 SSE 响应都经过同一层：
 * - `X-Frame-Options: DENY` / `frame-ancestors 'none'`：JWT 默认关闭时，局域网内任意网页
 *   都能把本机 Web UI 放进 iframe，诱使用户点按钮（点击劫持）。跨域读不到响应内容，
 *   但“替用户点一下”已经足够触发删除会话、发消息这类操作。
 * - `X-Content-Type-Options: nosniff`：上传文件按声明类型返回时，避免浏览器把内容猜成 HTML。
 * - `Referrer-Policy: no-referrer`：页面可能带 `?access_token=`，不要把完整地址带给外部 CDN。
 *
 * 刻意不设置 `script-src`：Web UI 的 Mermaid 等能力从 esm.sh 运行时加载，收紧脚本源会直接
 * 打断现有功能；本次只封住“被别的站点嵌入”这一个面。
 */
internal fun Application.installRikkaHubWebRuntime(
    port: Int,
    serveStatic: Boolean = true,
    module: Application.() -> Unit,
) {
    install(Compression)
    install(CORS) {
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Authorization)
        allowNonSimpleContentTypes = true
        // 前端页面与 API 同源，本来不需要 CORS。这里只给本机回环调试留口子：
        // 原来的 anyHost()+anyMethod() 等于允许任意网页跨源读写本机 API（无口令模式下可直接读全部会话）。
        allowHost("127.0.0.1:$port", schemes = listOf("http"))
        allowHost("localhost:$port", schemes = listOf("http"))
        allowMethod(HttpMethod.Get)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Delete)
    }
    install(SSE)
    install(DefaultHeaders) {
        header("X-Content-Type-Options", "nosniff")
        header("X-Frame-Options", "DENY")
        header("Referrer-Policy", "no-referrer")
    }
    // 逐路径 CSP：API 用 default-src 'none'，前端壳保持脚本可用（见 webSecurityHeadersPlugin）。
    install(webSecurityHeadersPlugin)
    if (serveStatic) {
        routing {
            staticResources("/", "static") {
                default("index.html")
                enableAutoHeadResponse()
                singlePageApplication()
            }
        }
    }
    module()
}

fun startWebServer(
    port: Int = 8080,
    host: String = "0.0.0.0",
    module: Application.() -> Unit
): EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration> {
    return embeddedServer(CIO, port = port, host = host, module = {
        installRikkaHubWebRuntime(port, module = module)
    })
}
