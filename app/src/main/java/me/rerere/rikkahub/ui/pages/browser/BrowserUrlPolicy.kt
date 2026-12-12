package me.rerere.rikkahub.ui.pages.browser

import java.net.URI

/** 浏览器地址栏只接受 http/https（以及空白页），拒绝 file/content/javascript 等本机桥。 */
object BrowserUrlPolicy {
    fun normalize(raw: String): String? {
        val input = raw.trim()
        if (input.isEmpty()) return null
        if (input == "about:blank") return input
        val candidate = if ("://" in input) input else "https://$input"
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        return candidate
    }

    fun hostOf(url: String): String = runCatching { URI(url).host.orEmpty() }.getOrDefault("")
}

/**
 * 标签会话的站点数据清理。WebView 的 CookieManager 是全进程共享的，
 * 这里只做“按当前站点失效 Cookie”，不宣称标签级隔离。
 */
object BrowserSessionPolicy {
    fun cookieNames(header: String): List<String> = header.split(';')
        .mapNotNull { part ->
            val name = part.substringBefore('=', "").trim()
            name.takeIf { candidate ->
                candidate.isNotEmpty() && candidate.length <= 64 &&
                    candidate.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' }
            }
        }
        .distinct()
}
