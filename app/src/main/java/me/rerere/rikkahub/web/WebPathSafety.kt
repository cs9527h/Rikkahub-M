package me.rerere.rikkahub.web

import me.rerere.rikkahub.data.files.FileFolders
import java.io.File

/**
 * `/api/files/path/{...}` 允许通过 Web 读取的 filesDir 顶层目录。
 *
 * 刻意只列用户内容目录：filesDir 根下还有 `datastore`（设置，含 API Key 与 Web 访问口令）等私有数据，
 * 只靠 canonicalPath 前缀校验等于把整个私有目录挂到 HTTP 上。
 */
internal val WEB_READABLE_FOLDERS = setOf(
    FileFolders.UPLOAD,
    FileFolders.AVATARS,
    FileFolders.MEDIA_CREATION,
    FileFolders.TOOL_OUTPUTS,
    "images",
)

/**
 * 基础路径校验：拒绝 `..` 段与绝对路径。
 *
 * Ktor 在把 `{path...}` 交给处理器之前已经做过百分号解码，所以这里看到的就是最终字符串，
 * 不需要再处理 `%2e%2e` 这类编码形式。
 */
internal fun isTraversalSafeRelativePath(path: String): Boolean =
    path.isNotEmpty() && !path.contains("..") && !path.startsWith("/")

/**
 * Web 可读文件的完整校验：基础路径校验 + 顶层目录白名单 + 规范化后仍位于 filesDir 内。
 *
 * 三层缺一不可：白名单挡住 `datastore/...`，规范化前缀挡住符号链接与 `a/../../b` 之类的拼接，
 * 基础校验挡住明显的穿越写法。
 */
internal fun isWebReadableFile(filesDir: File, relativePath: String): Boolean {
    if (!isTraversalSafeRelativePath(relativePath)) return false
    if (relativePath.substringBefore('/') !in WEB_READABLE_FOLDERS) return false
    // 只比较字符串前缀不够：upload 里若有一个指向 ../datastore 的符号链接，规范化后仍落在 filesDir 下，
    // 前缀校验会放行。这里对规范化结果重新求相对路径，并要求真实首段目录也在白名单里。
    val root = filesDir.canonicalFile
    val target = File(filesDir, relativePath).canonicalFile
    val canonicalRelative = target.relativeToOrNull(root) ?: return false
    val segments = canonicalRelative.invariantSeparatorsPath.split('/')
    if (segments.any { it.isEmpty() || it == ".." || it == "." }) return false
    return segments.first() in WEB_READABLE_FOLDERS
}
