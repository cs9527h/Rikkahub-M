package me.rerere.rikkahub.data.ai.transformers

import androidx.core.net.toFile
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.rerere.ai.provider.supportsNativePdfDocument
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.util.isPdfDocument
import me.rerere.ai.util.isProviderTextDocument
import me.rerere.document.DocxParser
import me.rerere.document.EpubParser
import me.rerere.document.PdfParser
import me.rerere.document.PptxParser
import me.rerere.rikkahub.data.datastore.findProvider
import java.io.File
import java.util.Locale

/**
 * 一份待注入的附件文本。
 *
 * [content] 是已经从 PDF/Word/文本里抽出来的正文；[workspacePath] 是同一个文件在 workspace 里的路径，
 * 有路径时模型还能用工具去读被预算截掉的剩余部分。
 */
internal data class DocumentPayload(
    val document: UIMessagePart.Document,
    val content: String,
    val workspacePath: String?,
)

/** 一条消息里所有附件展开后的总预算，约 2 万 Token。 */
internal const val DOCUMENT_PROMPT_TOTAL_CHARS = 40_000

/** 单个附件的展开上限，约 1 万 Token；再加总预算，避免一次塞进整本 PDF。 */
internal const val DOCUMENT_PROMPT_PER_DOCUMENT_CHARS = 20_000

/** 留给「已截断」说明和换行的余量，低于它就干脆不展开这份附件。 */
private const val DOCUMENT_TRUNCATION_RESERVE = 80

private const val DOCUMENT_TRUNCATED_WITH_PATH =
    "\n[内容过长，已按提示词预算截断；完整原文请用 workspace 工具读取该文件]"
private const val DOCUMENT_TRUNCATED = "\n[内容过长，已按提示词预算截断]"

/**
 * 把附件正文拼成插入到消息最前面的文本段。
 *
 * 几条约束都有对应用例盯着：
 * - 顺序与用户选择附件的顺序一致（旧实现逐个 `add(0, ...)`，多附件时会整体倒序）；
 * - 同一个文件重复选择只展开一次；
 * - 单份与总计都有上限，避免巨型 PDF 让整轮请求超上下文或直接 OOM；
 * - 截断不切开 UTF-16 代理对，别把 emoji 截成半个字符。
 */
internal fun buildDocumentPrompts(payloads: List<DocumentPayload>): List<UIMessagePart.Text> {
    val prompts = mutableListOf<UIMessagePart.Text>()
    val seenUrls = mutableSetOf<String>()
    var used = 0
    var skipped = 0
    for (payload in payloads) {
        if (!seenUrls.add(payload.document.url)) continue
        val overhead = renderDocumentPrompt(payload.document, "", payload.workspacePath).length
        val allowance = minOf(
            DOCUMENT_PROMPT_PER_DOCUMENT_CHARS,
            DOCUMENT_PROMPT_TOTAL_CHARS - used - overhead,
        )
        if (allowance <= DOCUMENT_TRUNCATION_RESERVE) {
            skipped++
            continue
        }
        val content = fitDocumentContent(payload.content, allowance, payload.workspacePath)
        val prompt = renderDocumentPrompt(payload.document, content, payload.workspacePath)
        prompts += UIMessagePart.Text(prompt)
        used += prompt.length
    }
    if (skipped > 0) {
        prompts += UIMessagePart.Text("[还有 $skipped 个附件的正文超出提示词预算，未展开]")
    }
    return prompts
}

private fun renderDocumentPrompt(
    document: UIMessagePart.Document,
    content: String,
    workspacePath: String?,
): String {
    val pathAttr = workspacePath?.let { " path=\"$it\"" } ?: ""
    return """
        <UploadFile name="${document.fileName}"$pathAttr>
        ```
        $content
        ```
        </UploadFile>
    """.trimIndent()
}

private fun fitDocumentContent(content: String, allowance: Int, workspacePath: String?): String {
    if (content.length <= allowance) return content
    val marker = if (workspacePath != null) DOCUMENT_TRUNCATED_WITH_PATH else DOCUMENT_TRUNCATED
    var budget = (allowance - marker.length).coerceAtLeast(0)
    var prefix = content.take(budget)
    // 不把代理对切开：宁可少一个字符，也不要发出半个 emoji 让下游编码器报错。
    if (prefix.isNotEmpty() && prefix.last().isHighSurrogate()) {
        prefix = prefix.dropLast(1)
        budget -= 1
    }
    return prefix + marker
}

/**
 * 一条消息里的文档该怎么进请求。
 *
 * 输入转换器与 Provider 都能读附件，谁读必须有唯一归属，否则同一份正文会进两次：
 * - PDF 且 Provider 原生支持（Claude / Gemini / Responses）→ 保留附件，Provider 发二进制；
 * - 其它 Provider 读不了的文档（非原生 PDF / pptx / epub）与文本、docx → 转换器抽正文，
 *   并把原附件从本次请求里移除，Provider 不再重复编码或补「看不到」的占位；
 * - xls 等未知二进制 → 保留附件，由 Provider 给明确占位，避免把二进制当正文。
 */
internal data class DocumentInlinePlan(
    val inline: List<UIMessagePart.Document>,
    val keep: List<UIMessagePart.Document>,
)

internal fun planDocumentInlining(
    documents: List<UIMessagePart.Document>,
    providerSupportsNativePdf: Boolean,
): DocumentInlinePlan {
    val inline = mutableListOf<UIMessagePart.Document>()
    val keep = mutableListOf<UIMessagePart.Document>()
    for (document in documents) {
        when {
            document.isPdfDocument() -> if (providerSupportsNativePdf) keep += document else inline += document
            document.isProviderTextDocument() -> inline += document
            document.isPptxOrEpub() -> inline += document
            else -> keep += document
        }
    }
    return DocumentInlinePlan(inline = inline, keep = keep)
}

private fun UIMessagePart.Document.isPptxOrEpub(): Boolean {
    val resolvedMime = mime.trim().lowercase(Locale.ROOT).substringBefore(';')
    if (resolvedMime == "application/vnd.openxmlformats-officedocument.presentationml.presentation" ||
        resolvedMime == "application/epub+zip"
    ) {
        return true
    }
    return fileName.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("pptx", "epub")
}

/**
 * 纯消息变换，读文件的能力通过参数注入，便于在 JVM 上直接断言「只注入一次」。
 */
internal suspend fun transformDocumentMessages(
    messages: List<UIMessage>,
    providerSupportsNativePdf: Boolean,
    readContent: suspend (UIMessagePart.Document) -> String,
    workspacePathOf: (UIMessagePart.Document) -> String?,
): List<UIMessage> {
    return messages.map { message ->
        val documents = message.parts.filterIsInstance<UIMessagePart.Document>()
        if (documents.isEmpty()) {
            message
        } else {
            val plan = planDocumentInlining(documents, providerSupportsNativePdf)
            if (plan.inline.isEmpty()) {
                message
            } else {
                val payloads = plan.inline.map { document ->
                    DocumentPayload(
                        document = document,
                        content = readContent(document),
                        workspacePath = workspacePathOf(document),
                    )
                }
                val prompts = buildDocumentPrompts(payloads)
                if (prompts.isEmpty()) {
                    message
                } else {
                    // 抽过正文的附件必须从请求里移除：Provider 再编码一次就是双份 Token，
                    // 对 Chat Completions 还会额外补一句「看不到文档」的自相矛盾占位。
                    val inlinedUrls = plan.inline.map { it.url }.toSet()
                    val remaining = message.parts.filterNot {
                        it is UIMessagePart.Document && it.url in inlinedUrls
                    }
                    message.copy(parts = prompts + remaining)
                }
            }
        }
    }
}

object DocumentAsPromptTransformer : InputMessageTransformer {
    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        return withContext(Dispatchers.IO) {
            val providerSupportsNativePdf = ctx.model
                .findProvider(ctx.settings.providers)
                ?.supportsNativePdfDocument == true
            transformDocumentMessages(
                messages = messages,
                providerSupportsNativePdf = providerSupportsNativePdf,
                readContent = { readDocumentContent(it) },
                workspacePathOf = { resolveWorkspacePath(it) },
            )
        }
    }

    private fun parsePdfAsText(file: File): String {
        return PdfParser.parserPdf(file)
    }

    private fun parseDocxAsText(file: File): String {
        return DocxParser.parse(file)
    }

    private fun parsePptxAsText(file: File): String {
        return PptxParser.parse(file)
    }

    private suspend fun parseEpubAsText(file: File): String {
        val context = currentCoroutineContext()
        return EpubParser.parse(file) { context.ensureActive() }
    }

    // 上传文件保存在 filesDir/upload 下, 该目录通过 proot 挂载到 workspace 的 /upload
    // 返回文件在 workspace 内的绝对路径, 便于 AI 用 workspace 工具直接读取原始文件
    private fun resolveWorkspacePath(document: UIMessagePart.Document): String? {
        val file = runCatching { document.url.toUri().toFile() }.getOrNull() ?: return null
        if (file.parentFile?.name != "upload") return null
        return "/upload/${file.name}"
    }

    private suspend fun readDocumentContent(document: UIMessagePart.Document): String {
        currentCoroutineContext().ensureActive()
        val file = runCatching { document.url.toUri().toFile() }.getOrNull()
            ?: return "[ERROR, invalid file uri: ${document.fileName}]"
        if (!file.exists() || !file.isFile) {
            return "[ERROR, file not found: ${document.fileName}]"
        }
        val cached = documentTextCache.get(file)
        if (cached != null) return cached
        return runCatching {
            when (document.mime) {
                "application/pdf" -> parsePdfAsText(file)
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> parseDocxAsText(file)
                "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> parsePptxAsText(file)
                "application/epub+zip" -> parseEpubAsText(file)
                else -> file.readText()
            }
        }.onSuccess { documentTextCache.put(file, it) }
            .getOrElse {
                if (it is CancellationException) throw it
                "[ERROR, failed to read file: ${document.fileName}]"
            }
    }
}

/**
 * 解析结果的有界缓存。
 *
 * 转换器每一轮都会遍历上下文里的**所有**历史消息，历史附件如果每次都重新解析 PDF，
 * 一轮请求就要重复几秒 CPU。文件被重新拷贝时长度或修改时间会变，缓存键随之失效。
 *
 * 只缓存成功结果；总量按字符数封顶，避免几本大部头 PDF 把常驻内存吃掉。
 */
internal class DocumentTextCache(
    private val maxEntries: Int = 8,
    private val maxChars: Int = 2_000_000,
) {
    private data class Key(val path: String, val length: Long, val lastModified: Long)

    private val entries = object : LinkedHashMap<Key, String>(16, 0.75f, true) {}
    private var totalChars = 0

    @Synchronized
    fun get(file: File): String? = entries[keyOf(file)]

    @Synchronized
    fun put(file: File, text: String) {
        if (text.length > maxChars) return
        entries.put(keyOf(file), text)?.let { totalChars -= it.length }
        totalChars += text.length
        val iterator = entries.entries.iterator()
        while (totalChars > maxChars || entries.size > maxEntries) {
            if (!iterator.hasNext()) break
            val entry = iterator.next()
            iterator.remove()
            totalChars -= entry.value.length
        }
    }

    @Synchronized
    fun clear() {
        entries.clear()
        totalChars = 0
    }

    private fun keyOf(file: File) = Key(file.absolutePath, file.length(), file.lastModified())
}

internal val documentTextCache = DocumentTextCache()
