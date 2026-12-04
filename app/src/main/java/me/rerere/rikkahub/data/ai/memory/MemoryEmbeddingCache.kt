package me.rerere.rikkahub.data.ai.memory

import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * RM-038：召回路径上的向量缓存与降级。
 *
 * 分工：
 * - [RemoteEmbeddingProvider] 负责联网，慢且可能失败；
 * - [CachingEmbeddingProvider] 让召回只用缓存命中的向量，缺失的文档向量丢到后台补，
 *   查询向量允许一次带超时的实时请求；任何失败都返回 null，调用方回退纯关键词。
 *
 * 缓存键是正文的 SHA-256：正文一改就是新键，旧向量自然失效，不需要版本号参与。
 */
internal class MemoryEmbeddingCache(private val capacity: Int = DEFAULT_CAPACITY) {
    private val entries = object : LinkedHashMap<String, FloatArray>(capacity, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>): Boolean =
            size > capacity
    }

    @Synchronized
    fun get(key: String): FloatArray? = entries[key]

    @Synchronized
    fun put(key: String, vector: FloatArray) {
        entries[key] = vector
    }

    @Synchronized
    fun size(): Int = entries.size

    @Synchronized
    fun clear() = entries.clear()

    companion object {
        /** 512 条 × 1536 维 × 4B ≈ 3MB 上限，够覆盖一次会话真正会用到的记忆。 */
        const val DEFAULT_CAPACITY = 512

        fun keyOf(text: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}

internal class CachingEmbeddingProvider(
    private val delegate: EmbeddingProvider,
    private val cache: MemoryEmbeddingCache = MemoryEmbeddingCache(),
    private val prefetchScope: CoroutineScope? = null,
    private val queryTimeoutMs: Long = 1_500,
) : EmbeddingProvider {

    /** 维度未知（0）时由调用方用「查询向量长度」对齐，见 MemoryRepository 的过滤。 */
    override val dimension: Int get() = delegate.dimension

    override val minCosine: Float get() = delegate.minCosine

    /** 同步路径只读缓存：召回主线程/调度线程上不允许发请求。 */
    override fun embed(text: String): FloatArray? = cache.get(MemoryEmbeddingCache.keyOf(text))

    override suspend fun embedQuery(text: String): FloatArray? {
        val key = MemoryEmbeddingCache.keyOf(text)
        cache.get(key)?.let { return it }
        val vector = try {
            withTimeoutOrNull(queryTimeoutMs) { delegate.embedQuery(text) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        if (vector != null && vector.isNotEmpty()) cache.put(key, vector)
        return vector
    }

    /**
     * 文档向量只返回缓存命中；没命中的在后台补，下一次召回才可能用上。
     * 这样「第一次开启向量」不会把一次聊天卡在几十条网络请求上。
     */
    override suspend fun embedDocuments(texts: List<String>): List<FloatArray?> {
        val keys = texts.map { MemoryEmbeddingCache.keyOf(it) }
        val hits = keys.map { cache.get(it) }
        val missing = texts.indices.filter { hits[it] == null }
        if (missing.isNotEmpty() && prefetchScope != null) {
            prefetchScope.launch {
                runCatching {
                    val batch = delegate.embedDocuments(missing.map { texts[it] })
                    batch.forEachIndexed { i, vector ->
                        // 契约只保证「顺序与入参对应」，没有保证长度相同：批次比入参长时
                        // missing[i] 会越界抛异常，被外层 runCatching 吞掉，整批向量静默丢弃
                        // （表现为「开了向量但永远不生效」）。缺位就跳过，绝不把向量配给别的文本。
                        val target = missing.getOrNull(i) ?: return@forEachIndexed
                        if (vector != null && vector.isNotEmpty()) cache.put(keys[target], vector)
                    }
                }
            }
        }
        return hits
    }
}
