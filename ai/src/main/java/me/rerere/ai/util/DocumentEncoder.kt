package me.rerere.ai.util

import me.rerere.ai.ui.UIMessagePart
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale

/**
 * 文档附件在发请求前的归一化结果。
 *
 * 各 Provider 能接受的文档形态不同：Claude / Responses / Gemini 可以直接收 PDF 二进制，
 * Chat Completions 没有文档内容块，只能读文本。把「读文件、判类型、限大小」集中在这里，
 * 让每个 Provider 只决定「怎么放进请求体」，避免像改造前那样在 `else -> {}` 里静默丢弃。
 */
sealed interface EncodedDocument {
    val fileName: String

    /** 可以直接内联成文本的文档（txt/md/csv/源码等）。 */
    data class Text(
        override val fileName: String,
        val text: String,
        val truncated: Boolean,
    ) : EncodedDocument

    /** 需要按 base64 传输的二进制文档，目前只有 Provider 明确支持时才走到这里（PDF）。 */
    data class Binary(
        override val fileName: String,
        val mimeType: String,
        val base64: String,
    ) : EncodedDocument

    /** 当前形态既不能内联成文本、也不能作为二进制发送；调用方必须留一条明确的占位说明。 */
    data class Unsupported(
        override val fileName: String,
        val mimeType: String,
        val reason: String,
    ) : EncodedDocument
}

/** 单个附件 base64 前的原始字节上限；超过后不构造请求体，改为明确占位，避免整轮请求 OOM/超限。 */
internal const val MAX_DOCUMENT_BYTES = 20L * 1024 * 1024

/** 内联文本的字符上限，避免一个超大日志文件把上下文和请求体撑爆。 */
internal const val MAX_DOCUMENT_TEXT_CHARS = 200_000

/** 读文本文件时最多读取的字节数；超过部分截断并标记。 */
private const val MAX_DOCUMENT_TEXT_BYTES = 8L * 1024 * 1024

private val TEXTUAL_MIME_TYPES = setOf(
    "application/json",
    "application/xml",
    "application/javascript",
    "application/x-javascript",
    "application/yaml",
    "application/x-yaml",
    "application/toml",
    "application/x-sh",
)

private val TEXT_EXTENSIONS = setOf(
    "txt", "md", "markdown", "mdx", "csv", "tsv", "json", "jsonl", "xml", "yaml", "yml", "toml",
    "ini", "properties", "env", "html", "htm", "css", "js", "jsx", "mjs", "cjs", "ts", "tsx",
    "vue", "svelte", "py", "rb", "lua", "sql", "java", "kt", "kts", "gradle", "dart", "php",
    "swift", "go", "rs", "cs", "c", "h", "cpp", "cc", "cxx", "hpp", "hh", "hxx", "sh", "bash",
    "zsh", "fish", "bat", "cmd", "ps1", "psm1", "proto", "graphql", "gql", "agc", "log",
)

private val MIME_BY_EXTENSION = mapOf(
    "pdf" to "application/pdf",
    "doc" to "application/msword",
    "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "xls" to "application/vnd.ms-excel",
    "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "ppt" to "application/vnd.ms-powerpoint",
    "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "epub" to "application/epub+zip",
    "json" to "application/json",
    "xml" to "application/xml",
    "csv" to "text/csv",
    "tsv" to "text/tab-separated-values",
    "html" to "text/html",
    "htm" to "text/html",
    "css" to "text/css",
    "md" to "text/markdown",
    "markdown" to "text/markdown",
    "txt" to "text/plain",
    "log" to "text/plain",
    "yaml" to "application/x-yaml",
    "yml" to "application/x-yaml",
)

/**
 * 读取并归一化文档附件。
 *
 * 不抛异常到调用方：本地文件不存在、data URL 格式错误等情况都返回 [Result.failure]，
 * 由 Provider 决定换成占位文本，消息里的其它 part 仍然照常发送。
 */
fun UIMessagePart.Document.encodeDocument(): Result<EncodedDocument> = runCatching {
    val resolvedMime = resolveMime()
    when {
        url.startsWith("data:", ignoreCase = true) -> decodeDataUrl(resolvedMime)
        url.startsWith("file://") -> decodeFile(resolvedMime)
        url.startsWith("content://") ->
            EncodedDocument.Unsupported(fileName, resolvedMime, "content URI is not readable here")
        url.startsWith("http://") || url.startsWith("https://") ->
            EncodedDocument.Unsupported(fileName, resolvedMime, "remote URL is not downloaded here")
        else -> throw IllegalArgumentException("Unsupported document URL")
    }
}

/** 该文档能否以文本形式内联给模型。 */
fun EncodedDocument.isTextLike(): Boolean = this is EncodedDocument.Text

/** 文本类文档给模型看的内容块：保留文件名，截断时明确标注，不让模型以为读到了全文。 */
fun EncodedDocument.asModelTextBlock(): String? = when (this) {
    is EncodedDocument.Text -> buildString {
        append("[Document: ").append(fileName).append("]\n")
        append(text)
        if (truncated) append("\n\n[Document truncated at ").append(MAX_DOCUMENT_TEXT_CHARS).append(" characters]")
    }
    else -> null
}

/** 不能发送的文档留一条确定说明，而不是在请求里消失。 */
fun EncodedDocument.asOmissionNotice(): String = when (this) {
    is EncodedDocument.Binary ->
        "[Document omitted: $fileName ($mimeType) cannot be sent by this provider]"
    is EncodedDocument.Unsupported ->
        "[Document omitted: $fileName ($mimeType): $reason]"
    is EncodedDocument.Text -> asModelTextBlock().orEmpty()
}

/** 文本类走内联正文，二进制/不支持类型走明确占位；两者都不会返回空字符串。 */
fun EncodedDocument.asTextOrNotice(): String = asModelTextBlock() ?: asOmissionNotice()

private fun UIMessagePart.Document.resolveMime(): String {
    val declared = mime.trim().lowercase(Locale.ROOT).substringBefore(';')
    if (declared.isNotEmpty() && declared != "text/*" && declared != "*/*" &&
        declared != "application/octet-stream"
    ) {
        return declared
    }
    val extension = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return MIME_BY_EXTENSION[extension] ?: "application/octet-stream"
}

private fun UIMessagePart.Document.isTextLike(mimeType: String): Boolean {
    if (mimeType.startsWith("text/") || mimeType in TEXTUAL_MIME_TYPES) return true
    return fileName.substringAfterLast('.', "").lowercase(Locale.ROOT) in TEXT_EXTENSIONS
}

private fun UIMessagePart.Document.decodeDataUrl(resolvedMime: String): EncodedDocument {
    // 前面已按忽略大小写判断过 "data:" 前缀，这里按固定长度截取，避免大写前缀被当成内容。
    val body = if (url.length > 5) url.substring(5) else ""
    val meta = body.substringBefore(',')
    val payload = body.substringAfter(',', "")
    if (payload.isEmpty()) throw IllegalArgumentException("Empty data URL")
    val declared = meta.substringBefore(';').trim().lowercase(Locale.ROOT)
        .takeIf { it.isNotEmpty() && it != "text/*" && it != "*/*" }
    val mimeType = declared ?: resolvedMime
    val isBase64 = meta.contains(";base64", ignoreCase = true)
    if (!isTextLike(mimeType)) {
        if (mimeType != "application/pdf") {
            return EncodedDocument.Unsupported(fileName, mimeType, "provider cannot read this file type")
        }
        if (!isBase64) {
            return EncodedDocument.Unsupported(fileName, mimeType, "data URL is not base64 encoded")
        }
        return EncodedDocument.Binary(fileName, mimeType, payload)
    }
    val text = if (isBase64) {
        String(Base64.getDecoder().decode(payload), StandardCharsets.UTF_8)
    } else {
        URLDecoder.decode(payload, StandardCharsets.UTF_8.name())
    }
    val (bounded, truncated) = truncate(text)
    return EncodedDocument.Text(fileName, bounded, truncated)
}

private fun UIMessagePart.Document.decodeFile(resolvedMime: String): EncodedDocument {
    val file = File(decodeFilePath(url))
    if (!file.isFile) throw IllegalArgumentException("Document file does not exist")
    if (isTextLike(resolvedMime)) {
        val (text, truncated) = readTextLimited(file)
        return EncodedDocument.Text(fileName, text, truncated)
    }
    if (resolvedMime == "application/pdf") {
        if (file.length() > MAX_DOCUMENT_BYTES) {
            return EncodedDocument.Unsupported(fileName, resolvedMime, "file is larger than 20 MB")
        }
        return EncodedDocument.Binary(fileName, resolvedMime, encodeFileToBase64(file))
    }
    return EncodedDocument.Unsupported(fileName, resolvedMime, "provider cannot read this file type")
}

private fun decodeFilePath(url: String): String {
    val raw = url.removePrefix("file://")
    if (raw.startsWith("/")) return URLDecoder.decode(raw, StandardCharsets.UTF_8.name())
    throw IllegalArgumentException("Only local file URLs are supported")
}

private fun readTextLimited(file: File): Pair<String, Boolean> {
    if (file.length() > MAX_DOCUMENT_TEXT_BYTES) {
        val bytes = ByteArrayOutputStream(MAX_DOCUMENT_TEXT_BYTES.toInt())
        FileInputStream(file).use { input ->
            val buffer = ByteArray(8 * 1024)
            var remaining = MAX_DOCUMENT_TEXT_BYTES
            while (remaining > 0) {
                val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read <= 0) break
                bytes.write(buffer, 0, read)
                remaining -= read
            }
        }
        val (text, _) = truncate(String(bytes.toByteArray(), StandardCharsets.UTF_8))
        return text to true
    }
    val (text, truncated) = truncate(file.readText(StandardCharsets.UTF_8))
    return text to truncated
}

private fun truncate(text: String): Pair<String, Boolean> {
    if (text.length <= MAX_DOCUMENT_TEXT_CHARS) return text to false
    return text.take(MAX_DOCUMENT_TEXT_CHARS) to true
}

private fun encodeFileToBase64(file: File): String {
    val output = ByteArrayOutputStream(file.length().toInt() + 3)
    val encoder = Base64.getEncoder().wrap(output)
    FileInputStream(file).use { input ->
        input.copyTo(encoder, 8 * 1024)
    }
    encoder.close()
    return output.toString(StandardCharsets.UTF_8.name())
}
