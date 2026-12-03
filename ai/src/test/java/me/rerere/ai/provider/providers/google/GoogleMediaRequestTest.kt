package me.rerere.ai.provider.providers.google

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.Base64

class GoogleMediaRequestTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun finalRequestPairsEachRecognizedMimeWithTheUntouchedFileBytes() {
        val wave = waveHeader()
        val movie = quickTimeHeader()
        val wavFile = folder.newFile("synthetic.mp3").apply { writeBytes(wave) }
        val movFile = folder.newFile("synthetic.mp4").apply { writeBytes(movie) }
        var requestBody: String? = null
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val sink = Buffer()
            checkNotNull(chain.request().body).writeTo(sink)
            requestBody = sink.readUtf8()
            throw IOException("Synthetic request captured before any connection")
        }.build()
        val model = Model(modelId = "gemini-2.5-flash", displayName = "Synthetic fixture")
        runCatching {
            runBlocking {
                withTimeoutOrNull(3_000) {
                    GoogleProvider(client).streamText(
                        ProviderSetting.Google(apiKey = "fixture-not-a-key"),
                        listOf(UIMessage(
                            role = MessageRole.USER,
                            parts = listOf(
                                UIMessagePart.Text("Synthetic fixture"),
                                UIMessagePart.Audio(wavFile.toPath().toUri().toString()),
                                UIMessagePart.Video(movFile.toPath().toUri().toString()),
                            ),
                        )),
                        TextGenerationParams(model = model, privateRequest = true),
                    ).collect { }
                }
            }
        }
        val body = Json.parseToJsonElement(checkNotNull(requestBody)).jsonObject
        val parts = body.getValue("contents").jsonArray.single().jsonObject.getValue("parts").jsonArray
        val media = parts.mapNotNull { it.jsonObject["inlineData"]?.jsonObject }.map {
            it.getValue("mimeType").jsonPrimitive.content to it.getValue("data").jsonPrimitive.content
        }
        assertEquals(
            listOf("audio/wav" to Base64.getEncoder().encodeToString(wave), "video/mov" to Base64.getEncoder().encodeToString(movie)),
            media,
        )
    }
}
