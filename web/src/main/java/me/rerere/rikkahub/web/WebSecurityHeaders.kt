package me.rerere.rikkahub.web

/**
 * 整个本地 Web 服务共用的响应头策略（静态前端 + API 都走这里）。
 *
 * 抽成纯对象是为了能在 JVM 单测里断言：`startWebServer` 本身要起 Ktor 引擎，测试里跑不动，
 * 而「哪个路径给哪套 CSP」正是需要被钉住的部分。
 */
internal object WebSecurityHeaders {
    const val NOSNIFF = "nosniff"

    /** 访问令牌可以通过 `?access_token=` 出现（`<img>`/`<video>` 带不了 Authorization 头），referrer 必须掐掉。 */
    const val REFERRER_POLICY = "no-referrer"

    const val FRAME_GUARD = "DENY"

    /** API 只回数据，不需要加载任何资源，也不该被当成文档渲染。 */
    const val CSP_API = "default-src 'none'; frame-ancestors 'none'; base-uri 'none'"

    /**
     * 前端静态资源（SPA 壳）。
     *
     * 这里刻意不写 `script-src`/`style-src`：React Router 的产物里可能有内联 hydration 脚本，
     * 在没有浏览器验证渠道的情况下收紧脚本源会把界面直接打死。只保留三条与执行能力无关、
     * 却能挡住点击劫持与 `object`/`base` 滥用的指令。
     */
    const val CSP_APP_SHELL = "frame-ancestors 'none'; object-src 'none'; base-uri 'self'"

    fun isApiPath(path: String): Boolean = path == "/api" || path.startsWith("/api/")

    fun cspFor(path: String): String = if (isApiPath(path)) CSP_API else CSP_APP_SHELL

    /** 需要追加到每个响应上的头（顺序固定，便于断言）。 */
    fun headersFor(path: String): List<Pair<String, String>> = listOf(
        "X-Content-Type-Options" to NOSNIFF,
        "Referrer-Policy" to REFERRER_POLICY,
        "X-Frame-Options" to FRAME_GUARD,
        "Content-Security-Policy" to cspFor(path),
    )
}
