package me.rerere.search

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class KimiSearchServiceTest {
    @Test
    fun `plain query only sends text_query and clamped limit`() {
        val body = KimiSearchService.buildSearchRequestBody(
            params = buildJsonObject { put("query", "kimi k2") },
            resultSize = 50,
        )

        assertEquals("kimi k2", body["text_query"]!!.jsonPrimitive.content)
        assertEquals(20, body["limit"]!!.jsonPrimitive.int)
        assertFalse(body.containsKey("sites"))
        assertFalse(body.containsKey("time_window"))
    }

    @Test
    fun `sites and dates map to api fields`() {
        val body = KimiSearchService.buildSearchRequestBody(
            params = buildJsonObject {
                put("query", "release")
                put("sites", buildJsonArray {
                    add(" moonshot.cn ")
                    add("")
                    add("kimi.com")
                })
                put("start_date", "2026-01")
                put("end_date", " ")
            },
            resultSize = 5,
        )

        assertEquals(
            listOf("moonshot.cn", "kimi.com"),
            body["sites"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        val timeWindow = body["time_window"]!!.jsonObject
        assertEquals("2026-01", timeWindow["start"]!!.jsonPrimitive.content)
        assertFalse(timeWindow.containsKey("end"))
    }

    @Test
    fun `search response maps snippet, date and chunks`() {
        val response = SearchService.json.decodeFromString<KimiSearchService.KimiSearchResponse>(
            """
            {
              "search_results": [
                {
                  "authority": "S", "date": "2026-06-01", "icon": "", "mime": "text/html",
                  "site_name": "Kimi", "snippet": "summary", "title": "API",
                  "url": "https://platform.kimi.com/docs/api/overview",
                  "chunks": [{"text": "low", "score": 0.1}, {"text": "high", "score": 1.2}]
                },
                {
                  "authority": "", "date": "", "icon": "", "mime": "", "site_name": "",
                  "snippet": "", "title": "No snippet", "url": "https://example.com",
                  "chunks": [{"text": "a", "score": 0.5}, {"text": "b", "score": 0.9}]
                }
              ]
            }
            """.trimIndent()
        )

        val items = KimiSearchService.mapSearchResult(response).items
        assertEquals("summary", items[0].text)
        assertEquals("2026-06-01", items[0].publishedDate)
        assertEquals(listOf("high", "low"), items[0].highlights)

        assertEquals("b", items[1].text)
        assertEquals(listOf("a"), items[1].highlights)
        assertNull(items[1].publishedDate)
    }

    @Test
    fun `endpoint falls back to default base url and trims slash`() {
        assertEquals(
            "https://api.moonshot.cn/v1/tools/search_pro",
            KimiSearchService.endpoint(SearchServiceOptions.KimiOptions(baseUrl = ""), "tools/search_pro"),
        )
        assertEquals(
            "https://api.moonshot.ai/v1/tools/fetch",
            KimiSearchService.endpoint(
                SearchServiceOptions.KimiOptions(baseUrl = "https://api.moonshot.ai/v1/"),
                "tools/fetch"
            ),
        )
    }

    @Test
    fun `http error code returns failure instead of throwing`() = runBlocking {
        val original = SearchService.httpClient
        try {
            SearchService.httpClient = OkHttpClient.Builder().addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(500)
                    .message("HTTP error")
                    .body(StringResponseBody("""{"error":{"message":"invalid key"}}"""))
                    .build()
            }.build()

            val options = SearchServiceOptions.KimiOptions(apiKey = "fixture-key")
            val searchResult = KimiSearchService.search(
                buildJsonObject { put("query", "test") },
                SearchCommonOptions(),
                options,
            )
            assertTrue("search must fail on HTTP 500", searchResult.isFailure)
            assertEquals(
                "Kimi search failed: #500 invalid key",
                searchResult.exceptionOrNull()?.message,
            )

            val scrapeResult = KimiSearchService.scrape(
                buildJsonObject { put("url", "https://example.test/page") },
                SearchCommonOptions(),
                options,
            )
            assertTrue("scrape must fail on HTTP 500", scrapeResult.isFailure)
            assertEquals(
                "Kimi fetch failed: #500 invalid key",
                scrapeResult.exceptionOrNull()?.message,
            )
        } finally {
            SearchService.httpClient = original
        }
    }

    @Test
    fun `kimi options are dispatched, labeled and factory-registered`() {
        val options = SearchServiceOptions.KimiOptions()

        assertSame(KimiSearchService, SearchService.getService(options))
        assertEquals("Kimi", options.displayName)

        val factoryOptions = SearchServiceOptions.FACTORIES[SearchServiceOptions.KimiOptions::class]!!.invoke()
        assertSame(KimiSearchService, SearchService.getService(factoryOptions))
        assertEquals(KimiSearchService.DEFAULT_BASE_URL, (factoryOptions as SearchServiceOptions.KimiOptions).baseUrl)
    }

    private class StringResponseBody(private val text: String) : ResponseBody() {
        private val buffer = Buffer().writeUtf8(text)
        override fun contentType() = null
        override fun contentLength() = buffer.size
        override fun source() = buffer
    }
}
