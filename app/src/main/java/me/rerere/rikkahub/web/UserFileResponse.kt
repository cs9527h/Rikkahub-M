package me.rerere.rikkahub.web

import java.util.Locale

/** Response metadata for a file served out of the app's private storage. */
internal data class UserFileResponse(
    val contentType: String,
    val disposition: String,
    val fileName: String,
)

/**
 * 上传方可以自己给 MIME。落在 App 源下内联返回的 HTML/SVG/JS 会被浏览器当成页面跑起来，
 * 直接读走前端存在 localStorage 里的访问令牌（web-ui/app/services/api.ts），
 * 所以这些类型一律降级成 `application/octet-stream` + `attachment`。
 *
 * 文件名只用于 `Content-Disposition`：去掉控制字符、引号和路径分隔符，
 * 避免 `"` 截断或 CR/LF 把响应头拆成两条。
 */
internal val SCRIPTABLE_CONTENT_TYPES = setOf(
    "text/html",
    "application/xhtml+xml",
    "image/svg+xml",
    "text/xml",
    "application/xml",
    "text/javascript",
    "application/javascript",
)

internal fun userFileResponse(contentType: String, fileName: String): UserFileResponse {
    val baseMime = contentType.substringBefore(';').trim().lowercase(Locale.ROOT)
    val inlineSafe = baseMime.isNotEmpty() && baseMime !in SCRIPTABLE_CONTENT_TYPES
    val safeName = fileName
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .filterNot { it.isISOControl() }
        .replace("\"", "")
        .trim()
        .ifBlank { "file" }
    return UserFileResponse(
        contentType = if (inlineSafe) contentType else "application/octet-stream",
        disposition = if (inlineSafe) "inline" else "attachment",
        fileName = safeName,
    )
}
