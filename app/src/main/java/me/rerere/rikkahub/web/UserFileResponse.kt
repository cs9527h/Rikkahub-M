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

/**
 * 只按 MIME 判定会漏掉「声明类型已经被降级成 text/plain」的脚本文件：
 * `webContentTypeFor` 把 `.js`/`.ts` 这类源码统一报成 `text/plain`（为了能直接查看），
 * 于是 `app.js` 在这层会被当成可以内联的安全类型。扩展名因此单独判一次：
 * 只要落到脚本扩展上，不论声明类型是什么，一律下载。
 */
internal val SCRIPTABLE_FILE_EXTENSIONS = setOf(
    "html",
    "htm",
    "xhtml",
    "svg",
    "xml",
    "js",
    "mjs",
)

internal fun userFileResponse(contentType: String, fileName: String): UserFileResponse {
    val baseMime = contentType.substringBefore(';').trim().lowercase(Locale.ROOT)
    val extension = fileName.substringAfterLast('.', "").substringBefore('?').trim().lowercase(Locale.ROOT)
    val inlineSafe = baseMime.isNotEmpty() &&
        baseMime !in SCRIPTABLE_CONTENT_TYPES &&
        extension !in SCRIPTABLE_FILE_EXTENSIONS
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
