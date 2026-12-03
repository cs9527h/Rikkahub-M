package me.rerere.ai.provider.providers

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.ClaudePromptCacheTtl
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.providers.claude.ClaudeProvider
import me.rerere.ai.provider.providers.google.GoogleProvider
import me.rerere.ai.provider.providers.openai.ChatCompletionsAPI
import me.rerere.ai.provider.providers.openai.ReasoningReplayFormat
import me.rerere.ai.provider.providers.openai.ResponseAPI
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.util.EncodedDocument
import me.rerere.ai.util.KeyRoulette
import me.rerere.ai.util.encodeDocument
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * RM-030：文档附件在四类 Provider 里都不再静默丢弃。
 *
 * 改造前 `UIMessagePart.Document` 在 Chat Completions / Responses / Claude / Gemini 的
 * 内容转换里都落进 `else -> {}` / `else -> null`，附件对模型完全不可见；
 * 「文本 + 文档」还会被 `isOnlyTextPart` 判成纯文本，连占位都没有。
 */
class DocumentMessageTest {

    private val chatCompletions = ChatCompletionsAPI(OkHttpClient(), KeyRoulette.default())
    private val responseApi = ResponseAPI(OkHttpClient(), KeyRoulette.default())
    private val claudeProvider = ClaudeProvider(OkHttpClient())
    private val googleProvider = GoogleProvider(OkHttpClient())

    private fun textDocument(name: String = "notes.txt"): UIMessagePart.Document {
        val payload = Base64.getEncoder().encodeToString("第一行：项目说明\n第二行：验收条件".toByteArray())
        return UIMessagePart.Document(
            url = "data:text/plain;base64,$payload",
            fileName = name,
            mime = "text/plain",
        )
    }

    private fun pdfDocument(name: String = "report.pdf"): UIMessagePart.Document =
        UIMessagePart.Document(
            url = "data:application/pdf;base64,JVBERi0xLjQKJcfsj6IKJSVFT0YK",
            fileName = name,
            mime = "application/pdf",
        )

    private fun docxDocument(name: String = "contract.docx"): UIMessagePart.Document =
        UIMessagePart.Document(
            url = "data:application/vnd.openxmlformats-officedocument.wordprocessingml.document;base64,UEsDBAo=",
            fileName = name,
            mime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        )

    private fun chatCompletionsMessages(messages: List<UIMessage>): JsonArray {
        val method = ChatCompletionsAPI::class.java.getDeclaredMethod(
            "buildMessages",
            List::class.java,
            Boolean::class.javaPrimitiveType,
            ReasoningReplayFormat::class.java,
            List::class.java,
        )
        method.isAccessible = true
        return method.invoke(
            chatCompletions,
            messages,
            true,
            ReasoningReplayFormat.REASONING_CONTENT,
            listOf(Modality.TEXT, Modality.IMAGE),
        ) as JsonArray
    }

    private fun claudeMessages(messages: List<UIMessage>): JsonArray {
        val method = ClaudeProvider::class.java.getDeclaredMethod(
            "buildMessages",
            List::class.java,
            Boolean::class.javaPrimitiveType,
            ClaudePromptCacheTtl::class.java,
        )
        method.isAccessible = true
        return method.invoke(claudeProvider, messages, false, ClaudePromptCacheTtl.FIVE_MINUTES) as JsonArray
    }

    private fun googleContents(messages: List<UIMessage>): JsonArray {
        val method = GoogleProvider::class.java.getDeclaredMethod("buildContents", List::class.java)
        method.isAccessible = true
        return method.invoke(googleProvider, messages) as JsonArray
    }

    private fun JsonObject.contentBlocks(): List<JsonObject> =
        this["content"]?.jsonArray?.map { it.jsonObject }.orEmpty()

    private fun JsonObject.blockTexts(): List<String> = contentBlocks().mapNotNull {
        it["text"]?.jsonPrimitive?.contentOrNull
    }

    private fun JsonObject.parts(): List<JsonObject> =
        this["parts"]?.jsonArray?.map { it.jsonObject }.orEmpty()

    @Test
    fun `text and text document are both sent on chat completions`() {
        val messages = chatCompletionsMessages(
            listOf(
                UIMessage(
                    role = MessageRole.USER,
                    parts = listOf(UIMessagePart.Text("看看附件"), textDocument()),
                )
            )
        )

        assertEquals(1, messages.size)
        val content = messages.single().jsonObject["content"]
        assertTrue("文本+文档不能塌缩成纯字符串 content", content is JsonArray)
        val texts = messages.single().jsonObject.blockTexts()
        assertTrue("原始文字必须保留，实际=$texts", texts.contains("看看附件"))
        assertTrue(
            "文本附件必须内联正文而不是被丢掉，实际=$texts",
            texts.any { it.contains("第一行：项目说明") && it.contains("notes.txt") },
        )
    }

    @Test
    fun `pdf on chat completions keeps an explicit placeholder`() {
        val messages = chatCompletionsMessages(
            listOf(UIMessage(role = MessageRole.USER, parts = listOf(pdfDocument())))
        )

        assertEquals("只有 PDF 的消息不能被整条丢掉", 1, messages.size)
        val texts = messages.single().jsonObject.blockTexts()
        assertTrue("PDF 占位缺失，实际=$texts", texts.any {
            it.contains("Document omitted") && it.contains("report.pdf")
        })
    }

    @Test
    fun `responses api sends pdf as input file`() {
        val messages = responseApi.buildMessages(
            listOf(UIMessage(role = MessageRole.USER, parts = listOf(pdfDocument())))
        )

        val block = messages.single().jsonObject.contentBlocks().single()
        assertEquals("input_file", block["type"]?.jsonPrimitive?.content)
        assertEquals("report.pdf", block["filename"]?.jsonPrimitive?.content)
        val fileData = block["file_data"]?.jsonPrimitive?.content.orEmpty()
        assertTrue("PDF 必须带 data URL，实际=$fileData", fileData.startsWith("data:application/pdf;base64,"))
    }

    @Test
    fun `responses api inlines text document`() {
        val messages = responseApi.buildMessages(
            listOf(
                UIMessage(
                    role = MessageRole.USER,
                    parts = listOf(UIMessagePart.Text("看这个"), textDocument()),
                )
            )
        )

        val texts = messages.single().jsonObject.blockTexts()
        assertTrue("原始文字缺失，实际=$texts", texts.contains("看这个"))
        assertTrue("文本附件正文缺失，实际=$texts", texts.any { it.contains("第二行：验收条件") })
    }

    @Test
    fun `responses without document support degrades pdf to placeholder`() {
        val messages = responseApi.buildMessages(
            listOf(UIMessage(role = MessageRole.USER, parts = listOf(pdfDocument()))),
            supportsDocumentInput = false,
        )

        val block = messages.single().jsonObject.contentBlocks().single()
        assertEquals("input_text", block["type"]?.jsonPrimitive?.content)
        val text = block["text"]?.jsonPrimitive?.content.orEmpty()
        assertTrue("不支持文档的后端必须留占位，实际=$text", text.contains("Document omitted") && text.contains("report.pdf"))
    }

    @Test
    fun `claude sends pdf as document base64 block`() {
        val messages = claudeMessages(
            listOf(UIMessage(role = MessageRole.USER, parts = listOf(pdfDocument())))
        )

        val block = messages.single().jsonObject.contentBlocks().single()
        assertEquals("document", block["type"]?.jsonPrimitive?.content)
        assertEquals("report.pdf", block["title"]?.jsonPrimitive?.content)
        val source = block["source"]?.jsonObject
        assertEquals("base64", source?.get("type")?.jsonPrimitive?.content)
        assertEquals("application/pdf", source?.get("media_type")?.jsonPrimitive?.content)
    }

    @Test
    fun `claude sends text document as text source`() {
        val messages = claudeMessages(
            listOf(UIMessage(role = MessageRole.USER, parts = listOf(textDocument("readme.md"))))
        )

        val block = messages.single().jsonObject.contentBlocks().single()
        assertEquals("document", block["type"]?.jsonPrimitive?.content)
        assertEquals("readme.md", block["title"]?.jsonPrimitive?.content)
        val source = block["source"]?.jsonObject
        assertEquals("text", source?.get("type")?.jsonPrimitive?.content)
        assertTrue(
            "正文缺失，实际=${source?.get("data")}",
            source?.get("data")?.jsonPrimitive?.content.orEmpty().contains("第一行：项目说明"),
        )
    }

    @Test
    fun `gemini sends pdf as inline data`() {
        val contents = googleContents(
            listOf(UIMessage(role = MessageRole.USER, parts = listOf(pdfDocument())))
        )

        val inline = contents.single().jsonObject.parts().single()["inlineData"]?.jsonObject
        assertEquals("application/pdf", inline?.get("mimeType")?.jsonPrimitive?.content)
        assertTrue(
            "PDF base64 缺失，实际=$inline",
            inline?.get("data")?.jsonPrimitive?.content.orEmpty().isNotEmpty(),
        )
    }

    @Test
    fun `unsupported docx never disappears from gemini request`() {
        val contents = googleContents(
            listOf(UIMessage(role = MessageRole.USER, parts = listOf(docxDocument())))
        )

        val text = contents.single().jsonObject.parts().single()["text"]?.jsonPrimitive?.content.orEmpty()
        assertTrue("docx 占位缺失，实际=$text", text.contains("Document omitted") && text.contains("contract.docx"))
    }

    @Test
    fun `document encoder reads local text file`() {
        val file = File.createTempFile("rm030-", ".md")
        try {
            file.writeText("# 标题\n正文")
            val document = UIMessagePart.Document(
                url = "file://" + file.absolutePath.replace(" ", "%20"),
                fileName = "local.md",
                mime = "text/markdown",
            )
            val encoded = document.encodeDocument().getOrThrow()
            assertTrue("文本文件应内联为文本，实际=$encoded", encoded is EncodedDocument.Text)
            assertTrue(
                "正文缺失，实际=$encoded",
                (encoded as EncodedDocument.Text).text.contains("# 标题"),
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun `docx paragraph text is extracted instead of placeholder`() {
        val bytes = docxBytes(
            """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>合同标题</w:t></w:r></w:p>
                <w:p><w:r><w:t>甲方</w:t></w:r><w:r><w:t xml:space="preserve"> &amp; 乙方</w:t></w:r></w:p>
              </w:body>
            </w:document>
            """.trimIndent()
        )
        val file = File.createTempFile("rm030-", ".docx")
        try {
            file.writeBytes(bytes)
            val document = UIMessagePart.Document(
                url = "file://" + file.absolutePath.replace(" ", "%20"),
                fileName = "合同.docx",
                mime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            )
            val encoded = document.encodeDocument().getOrThrow()
            assertTrue("docx 应内联为文本，实际=$encoded", encoded is EncodedDocument.Text)
            val text = (encoded as EncodedDocument.Text).text
            assertTrue("段落文本缺失，实际=$text", text.contains("合同标题") && text.contains("甲方 & 乙方"))
            assertTrue("不应泄漏 OOXML 标签，实际=$text", !text.contains("<w:p") && !text.contains("Heading1"))
        } finally {
            file.delete()
        }
    }

    private fun docxBytes(documentXml: String): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write(documentXml.toByteArray())
            zip.closeEntry()
        }
        return output.toByteArray()
    }
}
