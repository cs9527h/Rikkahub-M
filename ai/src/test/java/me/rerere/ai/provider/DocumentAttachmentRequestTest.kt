package me.rerere.ai.provider

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.mock.MockProviderGateway
import me.rerere.ai.provider.mock.ScriptedResponse
import me.rerere.ai.provider.mock.collectChunks
import me.rerere.ai.provider.providers.claude.ClaudeProvider
import me.rerere.ai.provider.providers.google.GoogleProvider
import me.rerere.ai.provider.providers.openai.OpenAIProvider
import me.rerere.ai.ui.UIMessage
import kotlinx.coroutines.test.runTest
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.util.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-030 / RM-031 文档附件的线上请求体回归（协议 × 附件类型矩阵）。
 *
 * 四个协议各一条：文本类附件内联正文并保留文件名，PDF 按各协议真实支持的形态发送
 * （OpenAI Responses `input_file`、Claude `document/base64`、Gemini `inlineData`），
 * 文件读不出来或类型不被接受时留明确占位而不是把整段内容静默丢掉。
 *
 * 用的是真实 Provider 入口 + 真实 OkHttp + 真实序列化，只把网络层换成
 * [MockProviderGateway]，因此断言的是最终发出的 JSON，而不是内部 DTO 字段。
 */
class DocumentAttachmentRequestTest {

    private val gateway = MockProviderGateway()

    private val textDocument = UIMessagePart.Document(
        url = "data:text/plain;base64,aGVsbG8=",
        fileName = "notes.txt",
        mime = "text/plain",
    )

    private val pdfDocument = UIMessagePart.Document(
        url = "data:application/pdf;base64,JVBERi0xLjQ=",
        fileName = "manual.pdf",
        mime = "application/pdf",
    )

    /** xlsx 既不能内联成文本，也不属于各协议直接接受的二进制文档类型。 */
    private val spreadsheetDocument = UIMessagePart.Document(
        url = "data:application/vnd.openxmlformats-officedocument.spreadsheetml.sheet;base64,UEsDBBQ=",
        fileName = "budget.xlsx",
        mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    )

    private fun model(id: String = "gpt-4o-mini") = Model(
        modelId = id,
        displayName = id,
    )

    private fun params(model: Model = model()) = TextGenerationParams(
        model = model,
        temperature = 0.2f,
        maxTokens = 128,
        reasoningLevel = ReasoningLevel.AUTO,
        sessionId = "fixed-session",
        privateRequest = true,
    )

    private fun messages(vararg parts: UIMessagePart) = listOf(
        UIMessage(
            role = MessageRole.USER,
            parts = listOf(UIMessagePart.Text("读一下附件")) + parts,
        ),
    )

    private fun sentBody(): JsonObject = json.parseToJsonElement(gateway.lastBody()).jsonObject

    private fun JsonArray.textBlocks(): List<JsonObject> =
        map { it.jsonObject }.filter { it["type"]?.jsonPrimitive?.content == "text" }

    private fun JsonArray.findText(predicate: (String) -> Boolean): String =
        textBlocks().first { predicate(it.getValue("text").jsonPrimitive.content) }
            .getValue("text").jsonPrimitive.content

    @Test
    fun `chat completions inlines a text document with its file name`() = runTest {
        gateway.respond(ScriptedResponse.sse("data: [DONE]\n\n"))
        OpenAIProvider(gateway.client)
            .streamText(
                ProviderSetting.OpenAI(apiKey = "fixture", baseUrl = "https://api.openai.com/v1"),
                messages(textDocument),
                params(),
            )
            .collectChunks()

        val content = sentBody()["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
        val text = content.findText { it.contains("[Document: notes.txt]") }
        assertTrue("正文应内联文件内容，实际：$text", text.contains("hello"))
    }

    @Test
    fun `responses api sends a pdf as input_file`() = runTest {
        gateway.respond(ScriptedResponse.sse("data: [DONE]\n\n"))
        OpenAIProvider(gateway.client)
            .streamText(
                ProviderSetting.OpenAI(
                    apiKey = "fixture",
                    baseUrl = "https://api.openai.com/v1",
                    useResponseApi = true,
                ),
                messages(pdfDocument),
                params(model = model(id = "gpt-4o-mini")),
            )
            .collectChunks()

        val content = sentBody()["input"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
        val file = content.map { it.jsonObject }
            .first { it["type"]?.jsonPrimitive?.content == "input_file" }
        assertEquals("manual.pdf", file["filename"]!!.jsonPrimitive.content)
        assertTrue(
            "PDF 应以 data URL 发送，实际：${file["file_data"]}",
            file["file_data"]!!.jsonPrimitive.content
                .startsWith("data:application/pdf;base64,"),
        )
    }

    @Test
    fun `claude sends a pdf as a base64 document block`() = runTest {
        gateway.respond(ScriptedResponse.sse("event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n"))
        ClaudeProvider(gateway.client)
            .streamText(
                ProviderSetting.Claude(apiKey = "fixture", baseUrl = "https://api.anthropic.com/v1"),
                messages(pdfDocument),
                params(model = model(id = "claude-sonnet-4")),
            )
            .collectChunks()

        val content = sentBody()["messages"]!!.jsonArray
            .map { it.jsonObject }
            .first { it["role"]!!.jsonPrimitive.content == "user" }["content"]!!.jsonArray
        val document = content.map { it.jsonObject }
            .first { it["type"]?.jsonPrimitive?.content == "document" }
        assertEquals("base64", document["source"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(
            "application/pdf",
            document["source"]!!.jsonObject["media_type"]!!.jsonPrimitive.content,
        )
        assertEquals("manual.pdf", document["title"]!!.jsonPrimitive.content)
    }

    @Test
    fun `gemini sends a pdf as inline data`() = runTest {
        gateway.respond(
            ScriptedResponse.sse(
                "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"ok\"}]},\"finishReason\":\"STOP\"}]}\n\n",
            ),
        )
        GoogleProvider(gateway.client)
            .streamText(
                ProviderSetting.Google(apiKey = "fixture", baseUrl = "https://generativelanguage.googleapis.com/v1beta"),
                messages(pdfDocument),
                params(model = model(id = "gemini-2.5-pro")),
            )
            .collectChunks()

        val parts = sentBody()["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
        val inline = parts.map { it.jsonObject }
            .first { it["inlineData"] != null }["inlineData"]!!.jsonObject
        assertEquals("application/pdf", inline["mimeType"]!!.jsonPrimitive.content)
        assertEquals("JVBERi0xLjQ=", inline["data"]!!.jsonPrimitive.content)
    }

    @Test
    fun `unreadable document leaves an explicit placeholder instead of dropping the turn`() = runTest {
        val remote = UIMessagePart.Document(
            url = "https://example.com/secret.docx",
            fileName = "secret.docx",
            mime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        )
        gateway.respond(ScriptedResponse.sse("data: [DONE]\n\n"))
        OpenAIProvider(gateway.client)
            .streamText(
                ProviderSetting.OpenAI(apiKey = "fixture", baseUrl = "https://api.openai.com/v1"),
                messages(remote),
                params(),
            )
            .collectChunks()

        val content = sentBody()["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
        val text = content.findText { it.contains("could not be read") || it.contains("omitted") }
        assertTrue("占位必须带上文件名，实际：$text", text.contains("secret.docx"))
    }

    @Test
    fun `unsupported spreadsheet type is degraded to an explicit notice in the body`() = runTest {
        gateway.respond(ScriptedResponse.sse("data: [DONE]\n\n"))
        OpenAIProvider(gateway.client)
            .streamText(
                ProviderSetting.OpenAI(apiKey = "fixture", baseUrl = "https://api.openai.com/v1"),
                messages(spreadsheetDocument),
                params(),
            )
            .collectChunks()

        val content = sentBody()["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
        val text = content.findText { it.contains("omitted") || it.contains("cannot read") }
        assertTrue("不支持的类型必须留在请求体里，实际：$text", text.contains("budget.xlsx"))
    }
}
