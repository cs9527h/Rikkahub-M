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
