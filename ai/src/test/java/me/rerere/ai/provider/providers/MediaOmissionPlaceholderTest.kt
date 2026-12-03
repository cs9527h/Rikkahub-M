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
import me.rerere.ai.provider.providers.openai.ChatCompletionsAPI
import me.rerere.ai.provider.providers.openai.ReasoningReplayFormat
import me.rerere.ai.provider.providers.openai.ResponseAPI
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.util.KeyRoulette
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-030：音频/视频附件不被静默丢弃。
 *
 * Chat Completions、Responses、Claude Messages 都没有通用的音频/视频内容块，
 * 改造前这些 part 在消息序列化时直接 `else -> {}` 掉，用户以为附件已经发出去，
 * 模型却完全看不到。现在统一留一条确定的占位文本，并保留同一消息里的其它 part。
 */
class MediaOmissionPlaceholderTest {

    private val chatCompletions = ChatCompletionsAPI(OkHttpClient(), KeyRoulette.default())
    private val responseApi = ResponseAPI(OkHttpClient(), KeyRoulette.default())
    private val claudeProvider = ClaudeProvider(OkHttpClient())

    private fun audio() = UIMessagePart.Audio("file:///tmp/voice.mp3")
    private fun video() = UIMessagePart.Video("file:///tmp/clip.mp4")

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
        return method.invoke(
            claudeProvider,
            messages,
            false,
            ClaudePromptCacheTtl.FIVE_MINUTES,
        ) as JsonArray
    }

    private fun JsonObject.blockTexts(): List<String> =
        this["content"]?.jsonArray?.mapNotNull { block ->
            block.jsonObject["text"]?.jsonPrimitive?.contentOrNull()
        }.orEmpty()

    @Test
    fun `chat completions keeps audio attachment as a placeholder text block`() {
        val messages = chatCompletionsMessages(
            listOf(
                UIMessage(
                    role = MessageRole.USER,
                    parts = listOf(UIMessagePart.Text("听听这段"), audio()),
                )
            )
        )

        assertEquals(1, messages.size)
        val texts = messages.first().jsonObject.blockTexts()
        assertTrue("原始文本必须保留，实际=$texts", texts.contains("听听这段"))
        assertTrue(
            "音频必须留下占位文本，实际=$texts",
            texts.any { it.contains("Audio omitted") },
        )
    }

    @Test
    fun `chat completions keeps video attachment as a placeholder text block`() {
        val messages = chatCompletionsMessages(
            listOf(
                UIMessage(
                    role = MessageRole.USER,
                    parts = listOf(video()),
                )
            )
        )

        assertEquals("只有视频的消息不能被整条丢掉", 1, messages.size)
        val texts = messages.first().jsonObject.blockTexts()
        assertTrue("视频必须留下占位文本，实际=$texts", texts.any { it.contains("Video omitted") })
    }

    @Test
    fun `chat completions still sends plain text unchanged`() {
        val messages = chatCompletionsMessages(
            listOf(UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("普通消息"))))
        )

        assertEquals(
            "普通文本消息必须保持纯字符串 content",
            "普通消息",
            messages.single().jsonObject["content"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun `responses api keeps audio and video attachments as input text`() {
        val messages = responseApi.buildMessages(
            listOf(
                UIMessage(
                    role = MessageRole.USER,
                    parts = listOf(UIMessagePart.Text("看看这个"), audio(), video()),
                )
            )
        )

        assertEquals(1, messages.size)
        val texts = messages.first().jsonObject.blockTexts()
        assertTrue("原始文本必须保留，实际=$texts", texts.contains("看看这个"))
        assertTrue("音频占位缺失，实际=$texts", texts.any { it.contains("Audio omitted") })
        assertTrue("视频占位缺失，实际=$texts", texts.any { it.contains("Video omitted") })
    }

    @Test
    fun `responses api does not drop an audio only message`() {
        val messages = responseApi.buildMessages(
            listOf(UIMessage(role = MessageRole.USER, parts = listOf(audio())))
        )

        assertEquals("只有音频的消息不能被整条丢掉", 1, messages.size)
        val texts = messages.single().jsonObject.blockTexts()
        assertTrue("音频必须留下占位文本，实际=$texts", texts.any { it.contains("Audio omitted") })
    }

    @Test
    fun `claude keeps audio and video attachments as text blocks`() {
        val messages = claudeMessages(
            listOf(
                UIMessage(
                    role = MessageRole.USER,
                    parts = listOf(UIMessagePart.Text("附件在下面"), audio(), video()),
                )
            )
        )

        assertEquals(1, messages.size)
        val texts = messages.single().jsonObject.blockTexts()
        assertTrue("原始文本必须保留，实际=$texts", texts.contains("附件在下面"))
        assertTrue("音频占位缺失，实际=$texts", texts.any { it.contains("Audio omitted") })
        assertTrue("视频占位缺失，实际=$texts", texts.any { it.contains("Video omitted") })
    }
}
