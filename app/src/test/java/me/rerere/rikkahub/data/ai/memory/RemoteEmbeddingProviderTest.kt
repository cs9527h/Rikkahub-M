package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.delay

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
