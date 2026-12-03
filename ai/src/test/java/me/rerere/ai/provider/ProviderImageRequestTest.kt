package me.rerere.ai.provider

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.providers.claude.ClaudeProvider
import me.rerere.ai.provider.providers.openai.OpenAIProvider
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.uuid.Uuid

/**
 * RM-030：图片在 Claude 与 Responses 两条协议里都真正进入了最终 HTTP 请求。
 *
 * 音频/视频占位见 `MediaOmissionPlaceholderTest`，文档见 `DocumentMessageTest`，
 * Chat Completions 的 data URI 见 `ChatCompletionsImageDataUriTest`；这里补齐剩下两条图片路径。
 */
class ProviderImageRequestTest {
    private val json = Json { prettyPrint = false }
    private val png = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="

    private class Capture : Interceptor {
        var body: String? = null
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            body = request.body?.let { payload ->
                val sink = okio.Buffer()
                payload.writeTo(sink)
                sink.readUtf8()
            }
            throw IOException("captured without network")
        }
    }

    private fun params(model: Model) = TextGenerationParams(
        model = model,
        temperature = null,
        tools = emptyList(),
        sessionId = Uuid.random().toString(),
        privateRequest = true,
    )

    private fun model(id: String) = Model(
        modelId = id,
        displayName = id,
        inputModalities = listOf(Modality.TEXT, Modality.IMAGE),
        abilities = emptyList(),
    )

    private fun userWithImage() = listOf(
        UIMessage(
            role = MessageRole.USER,
            parts = listOf(UIMessagePart.Text("这张图是什么"), UIMessagePart.Image(png)),
        )
    )

    @Test
    fun `claude sends the image as a base64 source block`() {
        val capture = Capture()
        val provider = ClaudeProvider(OkHttpClient.Builder().addInterceptor(capture).build())
        runCatching {
            runBlocking {
                withTimeoutOrNull(3_000) {
                    provider.streamText(
                        ProviderSetting.Claude(apiKey = "test-key", baseUrl = "https://example.invalid/v1"),
                        userWithImage(),
                        params(model("claude-sonnet-4-5")),
                    ).collect { }
                }
            }
        }
        val messages = json.parseToJsonElement(checkNotNull(capture.body)).jsonObject["messages"]!!.jsonArray
        val blocks = messages[0].jsonObject["content"]!!.jsonArray
        val image = blocks.map { it.jsonObject }.first { it["type"]?.jsonPrimitive?.content == "image" }
        assertEquals("base64", image["source"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("image/png", image["source"]!!.jsonObject["media_type"]!!.jsonPrimitive.content)
        val data = image["source"]!!.jsonObject["data"]!!.jsonPrimitive.content
        assertFalse("Claude 的 source.data 必须是裸 base64，不能带 data: 前缀", data.startsWith("data:"))
        assertTrue(data.length > 40)
    }

    @Test
    fun `responses api sends the image as input_image instead of dropping it`() {
        val capture = Capture()
        val provider = OpenAIProvider(OkHttpClient.Builder().addInterceptor(capture).build())
        runCatching {
            runBlocking {
                withTimeoutOrNull(3_000) {
                    provider.streamText(
                        ProviderSetting.OpenAI(apiKey = "test-key", baseUrl = "https://example.invalid/v1")
                            .copy(useResponseApi = true),
                        userWithImage(),
                        params(model("gpt-5-codex")),
                    ).collect { }
                }
            }
        }
        val input = json.parseToJsonElement(checkNotNull(capture.body)).jsonObject["input"]!!.jsonArray
        val image = input.map { it.jsonObject }
            .flatMap { item -> (item["content"] as? kotlinx.serialization.json.JsonArray)?.map { it.jsonObject } ?: emptyList() }
            .first { it["type"]?.jsonPrimitive?.content == "input_image" }
        assertTrue(
            "Responses 的 image_url 应是 data URI，实际 ${image["image_url"]}",
            image["image_url"]!!.jsonPrimitive.content.startsWith("data:image/png;base64,"),
        )
    }
}
