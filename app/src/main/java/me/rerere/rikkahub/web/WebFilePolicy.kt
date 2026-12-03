package me.rerere.rikkahub.web

import io.ktor.http.ContentType
import java.io.File

/**
 * `/api/files/path/{...}` 的最终解析结果（RM-067）。
 *
 * 刻意只有两种结果：越权（穿越、白名单外、规范化后逃逸）与不存在合并成同一个 [Rejected]，
 * 上层没有「说明原因」的余地，因此也不可能把「这条路径被策略拒绝」和「这个文件本来就不在」
 * 区分给客户端——探测者拿不到任何可用于枚举目录的信号。
 */
internal sealed interface WebFileResolution {
    /** 通过全部校验、可以安全读出的普通文件。 */
    data class Serveable(val file: File) : WebFileResolution

    /** 越权或不存在，统一由 [orThrow] 映射成同一个 404。 */
    data object Rejected : WebFileResolution
}

/**
 * 把「客户端给的相对路径」解析成「可以读出的文件」。
 *
 * 依次校验四层，任一层失败都落到 [WebFileResolution.Rejected]：
 * 1. 空路径直接拒绝（`/api/files/path/` 不带任何段）；
 * 2. 反复百分号解码后仍带穿越形态（`..` 段、反斜杠、NUL/控制字符）——覆盖 `%2e%2e` 与
 *    `%252e%252e` 这类 Ktor 只解一轮的情形；
 * 3. [isWebReadableFile]：顶层目录白名单 + 规范化后仍在 filesDir 内 + 首段白名单复查
 *    （挡住 `upload -> ../datastore` 这种规范化后仍落在 filesDir 里的符号链接）；
 * 4. 目标必须是**普通文件**：目录请求不能变成目录列表，也不允许顺带暴露目录结构。
 */
internal fun resolveWebFile(filesDir: File, requestedPath: String?): WebFileResolution {
    if (requestedPath.isNullOrEmpty()) return WebFileResolution.Rejected
    if (WebRequestPathGuard.isTraversalBearing(requestedPath)) return WebFileResolution.Rejected
    if (!isWebReadableFile(filesDir, requestedPath)) return WebFileResolution.Rejected
    val target = File(filesDir, requestedPath)
    // isFile 会跟随符号链接：链接指向目录或设备文件时同样被拒。
    if (!target.isFile) return WebFileResolution.Rejected
    return WebFileResolution.Serveable(target)
}

/**
 * 路由层唯一允许的「拒绝」出口：越权与不存在都是 `404 File not found`，
 * 状态码、错误正文、错误码字段完全一致。
 */
internal fun WebFileResolution.orThrow(): File = when (this) {
    is WebFileResolution.Serveable -> file
    // 与「文件不存在」用同一条文案：响应里不能出现「路径非法」这种能区分原因的信息。
    WebFileResolution.Rejected -> throw NotFoundException("File not found")
}

/**
 * 用户文件的响应类型。
 *
 * 上传方可以自己给 MIME，所以托管文件优先用登记的类型（磁盘名是 UUID，扩展名不可靠）；
 * 没有登记记录时按扩展名推断，未知类型落到 `application/octet-stream`。
 *
 * 这里只管「声明什么类型」，能否内联由 [userFileResponse] 决定：HTML/SVG/JS 会被降级成下载，
 * 否则上传的文件就能在 App 源下执行脚本、读走前端 localStorage 里的访问令牌。
 */
internal fun webContentTypeFor(fileName: String, managedMime: String?): String {
    if (!managedMime.isNullOrBlank()) return managedMime
    return when (fileName.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> ContentType.Image.JPEG.toString()
        "png" -> ContentType.Image.PNG.toString()
        "gif" -> ContentType.Image.GIF.toString()
        "webp" -> ContentType("image", "webp").toString()
        "svg" -> ContentType.Image.SVG.toString()
        "pdf" -> ContentType.Application.Pdf.toString()
        "json" -> ContentType.Application.Json.toString()
        "txt", "log", "conf", "config", "diff", "patch" -> ContentType.Text.Plain.toString()
        "md" -> ContentType("text", "markdown").toString()
        "html", "htm" -> ContentType.Text.Html.toString()
        "css" -> ContentType.Text.CSS.toString()
        "xml" -> ContentType.Text.Xml.toString()
        "csv" -> ContentType.Text.CSV.toString()
        "yml", "yaml" -> ContentType("text", "yaml").toString()
        "ini", "toml", "env" -> ContentType.Text.Plain.toString()
        "go", "py", "rs", "java", "kt", "c", "cpp", "h", "cs", "rb", "php",
        "swift", "dart", "scala", "sh", "bash", "zsh", "ts", "tsx",
        "jsx", "vue", "scss", "less", "sql", "graphql", "proto" -> ContentType.Text.Plain.toString()
        // 脚本类型显式声明成可执行类型，交给 userFileResponse 统一降级成下载；
        // 若在这里当 text/plain 内联返回，浏览器虽多不执行，但策略与 RM-067 的清单不一致。
        "js", "mjs", "cjs" -> ContentType.Text.JavaScript.toString()
        "mp4" -> ContentType("video", "mp4").toString()
        "webm" -> ContentType("video", "webm").toString()
        "mp3" -> ContentType.Audio.MPEG.toString()
        "wav" -> ContentType("audio", "wav").toString()
        "ogg" -> ContentType("audio", "ogg").toString()
        else -> ContentType.Application.OctetStream.toString()
    }
}
