package me.rerere.ai.provider

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.provider.mock.MockProviderGateway
import me.rerere.ai.provider.mock.ScriptedResponse
import me.rerere.ai.provider.providers.openai.OpenAIProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAIEmbeddingTest {
    private val gateway = MockProviderGateway()
    private val provider = OpenAIProvider(gateway.client)
    private val settings = ProviderSetting.OpenAI(baseUrl = "https://example.invalid/v1", apiKey = "test")
    private val params = EmbeddingGenerationParams(Model(modelId = "multilingual-embedding"), listOf("query", "note"))

    @Test
    fun `batch uses response indices to map vectors to the original inputs`() = runBlocking {
        gateway.respond(ScriptedResponse.json("""{"data":[{"index":1,"embedding":[0,1]},{"index":0,"embedding":[1,0]}]}"""))
        val result = provider.generateEmbedding(settings, params)
        assertEquals(listOf(listOf(1f, 0f), listOf(0f, 1f)), result.embeddings)
        val actual = Json.parseToJsonElement(gateway.lastBody()).jsonObject.getValue("input").jsonArray
        assertEquals(params.input, actual.map { it.jsonPrimitive.content })
    }

    @Test
    fun `duplicate indices are rejected`() = runBlocking {
        gateway.respond(ScriptedResponse.json("""{"data":[{"index":0,"embedding":[0,1]},{"index":0,"embedding":[1,0]}]}"""))
        val result = runCatching { provider.generateEmbedding(settings, params) }
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `cancellation closes an embedding response stalled after headers`() = runBlocking {
        val headersSent = CompletableDeferred<Unit>()
        val stalled = ScriptedResponse.stalled("{\"data\":")
        gateway.respond(ScriptedResponse(body = { call ->
            stalled.body(call).also { headersSent.complete(Unit) }
        }))
        val task = async { provider.generateEmbedding(settings, params) }
        withTimeout(5_000) { headersSent.await() }
        task.cancelAndJoin()
        assertTrue(gateway.lastCall?.isCanceled() == true)
    }
}
