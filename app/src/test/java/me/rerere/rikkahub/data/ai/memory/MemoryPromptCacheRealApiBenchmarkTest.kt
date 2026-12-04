package me.rerere.rikkahub.data.ai.memory

import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.buildJsonObject
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.providers.openai.OpenAIProvider
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.ai.buildBaseMessages
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in OpenAI-compatible Chat Completions benchmark. Ordinary CI never needs a credential. */
class MemoryPromptCacheRealApiBenchmarkTest {
    @Test
    fun `the live probe uses production request assembly and never rewrites the question`() = runBlocking {
        val bodies = mutableListOf<JsonArray>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("/v1/chat/completions", request.url.encodedPath)
            val buffer = Buffer()
            requireNotNull(request.body).writeTo(buffer)
            bodies += Json.parseToJsonElement(buffer.readUtf8()).jsonObject.getValue("messages").jsonArray
            Response.Builder()
                .request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(
                    """{"choices":[{"message":{"role":"assistant","content":"OK"}}]}"""
                        .toResponseBody("application/json".toMediaType()),
                ).build()
        }.build()
        val setting = ProviderSetting.OpenAI(baseUrl = "https://example.invalid/v1", apiKey = "test-key")
        val params = parameters("test-model", "cache-shape")
        val scenario = scenario(2_000)
        val transport = OpenAIProvider(client)
        transport.generateText(setting, scenario.cold, params)
        transport.generateText(setting, scenario.warm, params)

        assertEquals(2, bodies.size)
        val (cold, warm) = bodies
        assertEquals(cold, JsonArray(warm.take(cold.size)))
        assertEquals(listOf("assistant", "user", "user"), warm.drop(cold.size).map { it.field("role") })
        assertEquals(WARM_QUESTION, warm[warm.lastIndex - 1].field("content"))
        assertEquals(RECALL_PROMPT, warm.last().field("content"))
        assertTrue(cold.none { it.field("content")?.contains(RECALL_PROMPT) == true })
    }

    @Test
    fun `missing cache metrics are not reported as zero hits`() {
        assertNull(parseUsage("""{"usage":{"prompt_tokens":20}}""").cachedTokens)
        assertEquals(0, parseUsage("""{"usage":{"prompt_tokens_details":{"cached_tokens":0}}}""").cachedTokens)
        assertEquals(12, parseUsage("""{"usage":{"prompt_tokens_details":{"cached_tokens":12}}}""").cachedTokens)
    }

    @Test
    fun `real api reports cached tokens for a stable prefix`() = runBlocking {
        val baseUrl = System.getenv("RIKKAHUB_CACHE_BENCH_BASE_URL").orEmpty().trimEnd('/')
        val apiKey = System.getenv("RIKKAHUB_CACHE_BENCH_API_KEY").orEmpty()
        val model = System.getenv("RIKKAHUB_CACHE_BENCH_MODEL").orEmpty()
        assumeTrue("OpenAI Chat cache benchmark credentials not configured", listOf(baseUrl, apiKey, model).all { it.isNotBlank() })
        require(baseUrl.startsWith("https://")) { "Use an authorized HTTPS benchmark endpoint" }
        val sizes = System.getenv("RIKKAHUB_CACHE_BENCH_SIZES")?.split(',')?.map { it.trim().toInt() }
            ?: listOf(20_000, 40_000, 50_000)
        require(sizes.size in 1..3 && sizes.distinct().size == sizes.size && sizes.all { it in 2_000..50_000 })
        val setting = ProviderSetting.OpenAI(baseUrl = baseUrl, apiKey = apiKey)
        val rows = sizes.map { size ->
            val scenario = scenario(size)
            val params = parameters(model, "rm-cache-benchmark-$size")
            val cold = request(setting, params, scenario.cold)
            val warm = request(setting, params, scenario.warm)
            buildJsonObject {
                put("targetHistoryChars", size)
                put("cold", cold)
                put("warmWithRecall", warm)
            } to warm["cachedTokens"]?.jsonPrimitive?.intOrNull
        }
        val report = buildJsonObject {
            put("kind", "rm033-openai-chat-production-cache")
            put("model", model)
            put("sizes", JsonArray(rows.map { it.first }))
        }
        val dir = File("build/reports/memory-recall").apply { mkdirs() }
        File(dir, "prompt-cache-real-api.json").writeText(Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), report))
        assertTrue(
            "No warm hit confirmed for OpenAI Chat: null is missing telemetry, zero is an explicit miss",
            rows.all { (_, cached) -> cached != null && cached > 0 },
        )
    }

    private suspend fun request(
        setting: ProviderSetting.OpenAI,
        params: TextGenerationParams,
        messages: List<UIMessage>,
    ): JsonObject {
        var usage = Usage(null, null)
        var status: Int? = null
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .connectTimeout(20, TimeUnit.SECONDS)
            .callTimeout(180, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                chain.proceed(chain.request()).also { response ->
                    status = response.code
                    if (response.isSuccessful) usage = parseUsage(response.peekBody(256 * 1024L).string())
                }
            }.build()
        val started = System.nanoTime()
        try {
            OpenAIProvider(client).generateText(setting, messages, params)
        } catch (_: Exception) {
            // Never log the endpoint URL, response body, auth, or the production provider exception.
            throw AssertionError("OpenAI Chat probe failed (HTTP ${status ?: "unavailable"})")
        } finally {
            client.connectionPool.evictAll()
        }
        return buildJsonObject {
            put("promptTokens", usage.promptTokens?.let(::JsonPrimitive) ?: JsonNull)
            put("cachedTokens", usage.cachedTokens?.let(::JsonPrimitive) ?: JsonNull)
            put("millis", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started))
        }
    }

    private fun scenario(size: Int): Scenario {
        val seed = "Synthetic documentation records device layout behavior, feature toggles, and local project test notes. "
        val reference = seed.repeat((size / seed.length) + 1).take(size)
        val history = listOf(
            UIMessage.user("Synthetic project reference:\n$reference"),
            UIMessage.assistant("Reference recorded."),
            UIMessage.user("First check: respond OK."),
        )
        val cold = buildBaseMessages("Use the synthetic reference and respond OK.", history, 100)
        val question = UIMessage.user(WARM_QUESTION)
        val warm = buildBaseMessages(
            "Use the synthetic reference and respond OK.",
            history + UIMessage.assistant("OK") + question,
            100,
        ).withRecallInjection(
            RecallInjection(
                scope = "synthetic", prompt = RECALL_PROMPT, matches = emptyList(), excerpts = emptyList(),
                elapsedMillis = 0, query = WARM_QUESTION, considered = 0, filtered = 0, broad = false,
                filterReasons = emptyMap(),
            ),
            question.id,
        )
        return Scenario(cold, warm)
    }

    private fun parameters(model: String, session: String) = TextGenerationParams(
        model = Model(modelId = model, displayName = "Cache benchmark"), maxTokens = 16, sessionId = session,
        privateRequest = true,
    )

    private fun parseUsage(json: String): Usage {
        val usage = Json.parseToJsonElement(json).jsonObject["usage"] as? JsonObject
        val details = usage?.get("prompt_tokens_details") as? JsonObject
        return Usage(
            usage?.get("prompt_tokens")?.jsonPrimitive?.intOrNull,
            details?.get("cached_tokens")?.jsonPrimitive?.intOrNull,
        )
    }

    private fun kotlinx.serialization.json.JsonElement.field(key: String) = jsonObject[key]?.jsonPrimitive?.contentOrNull

    private data class Scenario(val cold: List<UIMessage>, val warm: List<UIMessage>)
    private data class Usage(val promptTokens: Int?, val cachedTokens: Int?)

    private companion object {
        const val WARM_QUESTION = "Second check: respond OK."
        const val RECALL_PROMPT = "<memory>\n- [stated] Synthetic UI fixture uses a dark theme.\n</memory>"
    }
}
