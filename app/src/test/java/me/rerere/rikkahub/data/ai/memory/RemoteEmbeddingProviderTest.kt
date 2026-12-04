package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * RM-038 远端 Embedding 的解析与降级契约：
 * 解析失败、超时、维度异常都必须返回 null（回退关键词），不能造 0 向量冒充「有效但无关」。
 */
class RemoteEmbeddingProviderTest {

    @Test
    fun `parses data array in index order`() {
        val body = """
            {"object":"list","model":"bge-m3","data":[
              {"object":"embedding","index":1,"embedding":[0.3,0.4]},
              {"object":"embedding","index":0,"embedding":[0.1,0.2]}
            ],"usage":{"prompt_tokens":2,"total_tokens":2}}
        """.trimIndent()
        val parsed = RemoteEmbeddingProvider.parseEmbeddingResponse(body)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.size)
        assertEquals(0.1f, parsed[0]!![0], 1e-6f)
        assertEquals(0.3f, parsed[1]!![0], 1e-6f)
    }

    @Test
    fun `missing or malformed entries become null instead of zero vectors`() {
        val body = """
            {"data":[
              {"index":0,"embedding":[0.1,0.2]},
              {"index":1,"embedding":["x","y"]},
              {"index":2}
            ]}
        """.trimIndent()
        val parsed = RemoteEmbeddingProvider.parseEmbeddingResponse(body)!!
        assertEquals(3, parsed.size)
        assertNotNull(parsed[0])
        assertNull(parsed[1])
        assertNull(parsed[2])
    }

    @Test
    fun `non finite numbers are rejected`() {
        val body = """{"data":[{"index":0,"embedding":[0.1,"NaN"]}]}"""
        // "NaN" 不是合法数字字面量，解析失败；整条作废而不是留一个 0
        assertNull(RemoteEmbeddingProvider.parseEmbeddingResponse(body))
    }

    @Test
    fun `broken json and empty data return null`() {
        assertNull(RemoteEmbeddingProvider.parseEmbeddingResponse("not json"))
        assertNull(RemoteEmbeddingProvider.parseEmbeddingResponse("""{"data":[]}"""))
        assertNull(RemoteEmbeddingProvider.parseEmbeddingResponse("""{"error":"no key"}"""))
    }

    @Test
    fun `document vectors only use cache and prefetch in background`() = runTest {
        val delegate = FakeProvider()
        val cache = MemoryEmbeddingCache(capacity = 8)
        val provider = CachingEmbeddingProvider(delegate, cache, prefetchScope = this, queryTimeoutMs = 1_000)

        val first = provider.embedDocuments(listOf("甲", "乙"))
        assertEquals(listOf(null, null), first)
        advanceUntilIdle()
        assertEquals(2, cache.size())

        // 第二次召回应全部命中缓存，且不再触发新的网络请求
        val callsBefore = delegate.documentCalls
        val second = provider.embedDocuments(listOf("甲", "乙"))
        assertTrue(second.all { it != null })
        advanceUntilIdle()
        assertEquals(callsBefore, delegate.documentCalls)
    }

    @Test
    fun `query embedding is cached and a failing delegate degrades to null`() = runTest {
        val delegate = FakeProvider()
        val cache = MemoryEmbeddingCache(capacity = 8)
        val provider = CachingEmbeddingProvider(delegate, cache, prefetchScope = this, queryTimeoutMs = 1_000)

        assertNotNull(provider.embedQuery("报销流程"))
        val calls = delegate.queryCalls
        assertNotNull(provider.embedQuery("报销流程"))
        assertEquals(calls, delegate.queryCalls)

        val failing = CachingEmbeddingProvider(object : FakeProvider() {
            override suspend fun embedQuery(text: String): FloatArray? = throw IllegalStateException("boom")
        }, MemoryEmbeddingCache(), prefetchScope = this, queryTimeoutMs = 1_000)
        assertNull(failing.embedQuery("任意"))
    }

    @Test
    fun `slow delegate times out and recall falls back`() = runTest {
        val slow = object : FakeProvider() {
            override suspend fun embedQuery(text: String): FloatArray? {
                delay(5_000)
                return floatArrayOf(1f, 2f)
            }
        }
        val provider = CachingEmbeddingProvider(slow, MemoryEmbeddingCache(), prefetchScope = this, queryTimeoutMs = 100)
        assertNull(provider.embedQuery("慢查询"))
    }

    @Test
    fun `cache evicts oldest entries beyond capacity`() {
        val cache = MemoryEmbeddingCache(capacity = 2)
        cache.put("a", floatArrayOf(1f))
        cache.put("b", floatArrayOf(2f))
        cache.put("c", floatArrayOf(3f))
        assertEquals(2, cache.size())
        assertNull(cache.get("a"))
        assertNotNull(cache.get("c"))
    }

    /**
     * 服务端少回条目时，列表长度必须还是输入条数：调用方按位置把向量配给记忆，
     * 一旦压缩长度，后面的向量会错位贴到别的记忆上——召回串味且日志里看不出来。
     */
    @Test
    fun `a sparse response keeps the input count so vectors cannot shift onto other memories`() {
        val body = """
            {"data":[
              {"index":0,"embedding":[0.1,0.2]},
              {"index":2,"embedding":[0.5,0.6]}
            ]}
        """.trimIndent()

        val parsed = RemoteEmbeddingProvider.parseEmbeddingResponse(body, expectedCount = 4)!!

        assertEquals(4, parsed.size)
        assertNotNull(parsed[0])
        assertNull("缺失的第 1 条必须是 null，不能把第 2 条顶上来", parsed[1])
        assertEquals(0.5f, parsed[2]!![0], 1e-6f)
        assertNull(parsed[3])
    }

    @Test
    fun `indices outside the input range and surplus entries are ignored`() {
        val body = """
            {"data":[
              {"index":0,"embedding":[0.1]},
              {"index":7,"embedding":[0.9]},
              {"index":1,"embedding":[0.2]}
            ]}
        """.trimIndent()

        val parsed = RemoteEmbeddingProvider.parseEmbeddingResponse(body, expectedCount = 2)!!

        assertEquals(2, parsed.size)
        assertEquals(0.1f, parsed[0]!![0], 1e-6f)
        assertEquals(0.2f, parsed[1]!![0], 1e-6f)
    }

    @Test
    fun `all entries missing still degrades to a full null list of input size`() {
        val parsed = RemoteEmbeddingProvider.parseEmbeddingResponse(
            """{"data":[{"index":0},{"index":1}]}""",
            expectedCount = 2,
        )
        // 一条都对不上时返回 null，由调用方整批回退关键词
        assertNull(parsed)
    }

    @Test
    fun `mixed response never assigns missing or malformed indices to positions`() = runTest {
        val provider = providerReturning(
            """{"data":[
                {"index":3,"embedding":[0.4]},
                {"embedding":[0.9]},
                {"index":"bad","embedding":[0.8]},
                {"index":0,"embedding":[0.1]}
            ]}""",
        )

        assertEquals(listOf(0.1f, null, null, 0.4f), provider.embedDocuments(listOf("a", "b", "c", "d")).map {
            it?.single()
        })
    }

    @Test
    fun `duplicate indices invalidate the ambiguous slot and preserve unique slots`() = runTest {
        val provider = providerReturning(
            """{"data":[
                {"index":0,"embedding":[0.1]},
                {"index":1,"embedding":[0.2]},
                {"index":1},
                {"index":1,"embedding":[0.9]},
                {"index":2,"embedding":[0.3]}
            ]}""",
        )

        assertEquals(listOf(0.1f, null, 0.3f), provider.embedDocuments(listOf("a", "b", "c")).map { it?.single() })
    }

    @Test
    fun `wholly unindexed responses require a complete positional batch`() = runTest {
        val provider = providerReturning("""{"data":[{"embedding":[0.1]},{"embedding":[0.2]}]}""")

        assertEquals(listOf(0.1f, 0.2f), provider.embedDocuments(listOf("a", "b")).map { it?.single() })
        assertEquals(listOf(null, null, null), provider.embedDocuments(listOf("a", "b", "c")))
    }

    @Test
    fun `a delegate returning more vectors than requested cannot shift the cache`() = runTest {
        val cache = MemoryEmbeddingCache(capacity = 8)
        // 契约只保证「顺序与入参对应」，没有保证长度：多回来的向量必须被忽略，
        // 不能越界抛异常把整批缓存丢掉，更不能把自己的向量配给别的文本。
        val delegate = object : FakeProvider() {
            override suspend fun embedDocuments(texts: List<String>): List<FloatArray?> =
                texts.map { floatArrayOf(it.length.toFloat(), 1f) } + listOf(floatArrayOf(9f, 9f), floatArrayOf(9f, 9f))
        }
        val provider = CachingEmbeddingProvider(delegate, cache, prefetchScope = this, queryTimeoutMs = 1_000)

        provider.embedDocuments(listOf("甲", "乙"))
        advanceUntilIdle()

        assertEquals(2, cache.size())
        assertArrayEquals(floatArrayOf(1f, 1f), checkNotNull(cache.get(MemoryEmbeddingCache.keyOf("甲"))), 1e-6f)
        assertArrayEquals(floatArrayOf(1f, 1f), checkNotNull(cache.get(MemoryEmbeddingCache.keyOf("乙"))), 1e-6f)
    }

    @Test
    fun `a delegate returning fewer vectors only fills the prefix`() = runTest {
        val cache = MemoryEmbeddingCache(capacity = 8)
        val delegate = object : FakeProvider() {
            override suspend fun embedDocuments(texts: List<String>): List<FloatArray?> =
                listOf(floatArrayOf(1f, 0f))
        }
        val provider = CachingEmbeddingProvider(delegate, cache, prefetchScope = this, queryTimeoutMs = 1_000)

        provider.embedDocuments(listOf("甲", "乙"))
        advanceUntilIdle()

        assertEquals(1, cache.size())
        assertArrayEquals(floatArrayOf(1f, 0f), checkNotNull(cache.get(MemoryEmbeddingCache.keyOf("甲"))), 1e-6f)
        assertNull("没拿到向量的文本不能借用别人的向量", cache.get(MemoryEmbeddingCache.keyOf("乙")))
    }

    private fun providerReturning(body: String): RemoteEmbeddingProvider {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        return RemoteEmbeddingProvider(client, "https://example.invalid/embeddings", "test-key", "test-model")
    }

    private open class FakeProvider : EmbeddingProvider {
        var queryCalls = 0
        var documentCalls = 0

        override val dimension: Int = 2

        override fun embed(text: String): FloatArray? = null

        override suspend fun embedQuery(text: String): FloatArray? {
            queryCalls++
            return floatArrayOf(text.length.toFloat(), 1f)
        }

        override suspend fun embedDocuments(texts: List<String>): List<FloatArray?> {
            documentCalls++
            return texts.map { floatArrayOf(it.length.toFloat(), 1f) }
        }
    }
}
