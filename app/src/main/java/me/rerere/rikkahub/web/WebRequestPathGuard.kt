package me.rerere.rikkahub.web

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.request.path
import io.ktor.server.response.respondText

/**
 * 请求目标的穿越形态判定（RM-067）。
 *
 * 静态前端由 `staticResources(..., singlePageApplication())` 托管，任何未命中静态资源的路径都会被
 * 回退分支接住并返回 `200 + index.html`。于是 `/..%2f..%2fdatastore/settings.json` 这类探测在日志里
 * 看起来是「正常访问首页」而不是被拒绝——真正危险的路径（`/api/files/path/{...}`）另有校验，
 * 但静态回退把「穿越请求」变成了无法从状态码上区分的东西。
 *
 * 这里把「这条原始请求目标看起来像不像穿越」做成不依赖 Ktor、不依赖文件系统的纯函数：
 * - 原始请求目标可能带百分号编码（`%2e%2e%2f`），也可能被编码两次（`%252e%252e%252f`），
 *   所以判定前反复解码，直到不再变化；
 * - 反斜杠一律拒绝：Windows 客户端与部分代理会把它当分隔符，安卓侧不是；
 * - NUL 与其他控制字符一律拒绝；
 * - 只有**整段**等于 `..` 才判定为穿越，`a..b.txt` 这种名字本身不算（是否可读由
 *   [isWebReadableFile] 的白名单与规范化校验继续收口）。
 */
internal object WebRequestPathGuard {
    /** 最多解三轮：单编码、双编码、以及个别代理再包一层的情形。 */
    private const val MAX_DECODE_ROUNDS = 3

    /**
     * 该请求目标是否带穿越形态。`true` 表示必须在进入路由之前拒绝。
     */
    fun isTraversalBearing(requestTarget: String): Boolean {
        if (requestTarget.isEmpty()) return false
        var current = requestTarget
        repeat(MAX_DECODE_ROUNDS) {
            if (hasUnsafeShape(current)) return true
            val decoded = decodePercentEncoding(current)
            if (decoded == current) return false
            current = decoded
        }
        return hasUnsafeShape(current)
    }

    /**
     * 只解 `%XX`，不把 `+` 当空格——路径里 `+` 是普通字符，按表单规则解会误伤真实文件名。
     * 非法转义原样保留，交给后续判定处理。
     */
    fun decodePercentEncoding(value: String): String {
        if (value.indexOf('%') < 0) return value
        val out = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            val ch = value[index]
            if (ch == '%' && index + 2 < value.length) {
                val high = hexValue(value[index + 1])
                val low = hexValue(value[index + 2])
                if (high >= 0 && low >= 0) {
                    out.append(((high shl 4) or low).toChar())
                    index += 3
                    continue
                }
            }
            out.append(ch)
            index += 1
        }
        return out.toString()
    }

    private fun hasUnsafeShape(target: String): Boolean {
        for (ch in target) {
            // NUL 会截断后续判定；其余控制字符不该出现在路径里。
            if (ch == '\u0000') return true
            if (ch == '\\') return true
            if (ch.code < 0x20 || ch.code == 0x7F) return true
        }
        return target.split('/').any { it == ".." }
    }

    private fun hexValue(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> ch - 'a' + 10
        in 'A'..'F' -> ch - 'A' + 10
        else -> -1
    }
}

/**
 * 在 `Plugins` 阶段拦截带穿越形态的请求目标，直接回 `400` 并结束管线。
 *
 * 装在这里（而不是每条路由里）是因为它要挡的是「没有路由接住、随后被 SPA 回退成 200」这条路径；
 * 一旦进入路由阶段，静态回退已经无法区分「命中」与「被回退」。
 *
 * 回 400 而不是 404：请求目标本身形态非法，属于请求解析层的问题；路由层的越权与不存在则统一回 404
 * （见 [resolveWebFile]），两层各自一致，探测者无法从状态码里读出「路径被策略拒绝」还是「文件不存在」。
 */
internal fun Application.installWebRequestPathGuard() {
    intercept(ApplicationCallPipeline.Plugins) {
        // path() 是原始（未解码）请求目标，去掉查询串；解码由 WebRequestPathGuard 自己反复做。
        if (WebRequestPathGuard.isTraversalBearing(call.request.path())) {
            call.respondText(
                text = "Bad Request",
                status = HttpStatusCode.BadRequest,
                contentType = ContentType.Text.Plain,
            )
            finish()
        }
    }
}
