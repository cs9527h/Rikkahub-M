package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.sqrt

/**
 * RM-038：可插拔的文本向量来源。
 *
 * 生产召回路径不绑定任何具体 embedding 服务：需要混合检索时由上层注入一个实现；
 * 实现返回 null 表示当前算不出向量（离线、未配置或文本为空），调用方必须逐字节回退到
 * 纯关键词召回，行为与没有向量时完全一致。
 *
 * 约束：
 * - 确定性：同一文本每次调用必须得到同一向量；
 * - 线程安全：召回可能在协程调度线程上并发调用；
 * - 不联网、不持有可观测状态：实现本身不做缓存之外的副作用。
 *
 * 注意：本接口的实现分两类，不要混淆——
 * - [LocalDeterministicEmbeddingProvider]：本地词面哈希向量，**不是神经 embedding**，
 *   只解决「换个说法但用词有重叠时能互相召回」的兜底；
 * - 未来接入的远端/本地神经模型 embedding：需要额外配置与服务，缺失时属外部阻塞，
 *   不能用本地哈希向量冒充语义向量。
 */
interface EmbeddingProvider {
    /**
     * 把一段文本编码成定长向量；算不出时返回 null。
     * 返回的向量维度必须与该实现的 [dimension] 一致。
     */
    fun embed(text: String): FloatArray?

    /** 向量维度；同一次召回里记忆向量与查询向量必须同维度。 */
    val dimension: Int

    /**
     * 该来源的相似度准入阈值。
     *
     * 真 embedding（MiniLM 一类）同义改写通常 0.65~0.85，沿用 [MemoryVectorIndex.MIN_COSINE] 0.62 合适；
     * 本地词面哈希向量的分值整体偏低，若沿用 0.62 这条路径几乎永远不触发，等于没接。
     */
    val minCosine: Float get() = MemoryVectorIndex.MIN_COSINE
    /** 批量编码；默认逐个调用。远端实现应覆盖此方法，把一次召回的文件合并成一批。 */
    fun embedAll(texts: List<String>): List<FloatArray?> = texts.map { embed(it) }
}

/**
 * RM-038 默认离线路径：本地、确定性的词面哈希向量。
 *
 * **这不是神经 embedding。** 它不理解语义，只把文本的中文二元组与英文/数字词元
 * 用稳定哈希投到固定维度的词袋向量上，再做 L2 归一化。作用是给混合检索一条完全离线、
 * 可复现的兜底路径：用词有重叠的两种说法能得到相近向量，词面完全不相关的文本相似度接近 0。
 *
 * 边界（评测与报告必须如实写明）：
 * - 同义词、跨语言、语序反转这类真正的语义匹配，本实现帮不上忙；
 * - 它不能替代远端或本地神经 embedding；真实 embedding 服务在仓库中尚不存在，
 *   属外部阻塞，不得把本实现的分数写成「语义向量召回收益」。
 *
 * 确定性：同一文本 → 同一向量；无 IO、无随机数、无线程间可变状态。
 */
class LocalDeterministicEmbeddingProvider : EmbeddingProvider {

    override val dimension: Int = DIM

    /**
     * 本地词面哈希向量的准入阈值。
     *
     * 0.42 是在仓库内 100 条标注集上量出来的：低于它，无答案探针的误召回增长快于召回收益；
     * 高于它，真正「换了说法但共享词面」的记忆排不上来。它是**在标注集上调的**，
     * 换到真实用户分布不保证同样收益，`MemoryHybridRecallTest` 只锁住「不比纯关键词差」。
     */
    override val minCosine: Float = 0.42f

    override fun embed(text: String): FloatArray? {
        val tokens = recallTokens(text)
        if (tokens.isEmpty()) return null
        val vector = FloatArray(DIM)
        for (token in tokens) vector[bucket(token)] += 1f
        var norm = 0.0
        for (value in vector) norm += value.toDouble() * value
        norm = sqrt(norm)
        if (norm == 0.0) return null
        for (i in vector.indices) vector[i] = (vector[i] / norm).toFloat()
        return vector
    }

    private fun recallTokens(text: String): List<String> {
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        val tokens = ArrayList<String>()
        // 英文单词 / 数字 / 下划线组合
        WORD_REGEX.findAll(normalized).forEach { tokens += it.value }
        // 连续汉字切二元组（单字成词时保留单字）
        val hanRun = StringBuilder()
        fun flushHan() {
            when {
                hanRun.length >= 2 -> for (i in 0 until hanRun.length - 1) tokens += hanRun.substring(i, i + 2)
                hanRun.length == 1 -> tokens += hanRun.toString()
            }
            hanRun.setLength(0)
        }
        for (ch in normalized) {
            if (Character.UnicodeScript.of(ch.code) == Character.UnicodeScript.HAN) hanRun.append(ch)
            else flushHan()
        }
        flushHan()
        return tokens
    }

    private fun bucket(token: String): Int {
        // FNV-1a 32 位，保证同一词元稳定落到同一桶
        var hash = 2166136261.toInt()
        for (byte in token.toByteArray(Charsets.UTF_8)) {
            hash = hash xor (byte.toInt() and 0xff)
            hash = hash * 16777615
        }
        return (hash and 0x7fffffff) % DIM
    }

    companion object {
        /** 固定维度：与 [MemoryVectorIndex] 的余弦比对一致即可，不需要对齐任何外部模型。 */
        const val DIM = 128
        private val WORD_REGEX = Regex("[a-z0-9_]+")
    }
}

/**
 * 带超时、异常兜底与熔断的 embedding 运行时。
 *
 * 聊天路径最怕的不是「没有向量」，而是向量服务挂起把整轮请求卡死。这里保证：
 * - 主 provider 超过 [timeoutMs] 就当失败，不等待；
 * - 抛异常同样当失败，不向上泄漏；
 * - 连续失败 [failureThreshold] 次后熔断 [cooldownMs]，期间直接用本地兜底；
 * - 本地兜底也失败时返回 null，调用方走纯关键词召回。
 */
class MemoryEmbeddingRuntime(
    private val primary: EmbeddingProvider?,
    private val fallback: EmbeddingProvider? = LocalDeterministicEmbeddingProvider(),
    private val timeoutMs: Long = 120L,
    private val failureThreshold: Int = 3,
    private val cooldownMs: Long = 60_000L,
) {
    private var failures = 0
    private var disabledUntil = 0L
    private var lastFallbackReason: String? = null

    val dimension: Int get() = primary?.dimension ?: fallback?.dimension ?: 0

    /** 守护线程池：超时后可以中断卡住的实现，不会拖住协程调度线程。 */
    private val executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "memory-embedding").apply { isDaemon = true }
    }

    /** 最近一次回退原因，供召回诊断；null 表示没有回退。 */
    fun fallbackReason(): String? = lastFallbackReason

    suspend fun embed(text: String): FloatArray? {
        if (text.isBlank()) return null
        val now = System.currentTimeMillis()
        if (primary == null) {
            lastFallbackReason = "未配置向量服务，使用本地词面向量"
            return runCatching { fallback?.embed(text) }.getOrNull()?.takeIf { it.isNotEmpty() }
        }
        if (now < disabledUntil) {
            lastFallbackReason = "向量服务连续失败，熔断中"
            return runCatching { fallback?.embed(text) }.getOrNull()?.takeIf { it.isNotEmpty() }
        }
        val vector = withContext(Dispatchers.IO) {
            runWithDeadline(timeoutMs) { primary.embed(text) }
        }
        if (vector != null && vector.isNotEmpty()) {
            failures = 0
            lastFallbackReason = null
            return vector
        }
        failures++
        if (failures >= failureThreshold) disabledUntil = now + cooldownMs
        lastFallbackReason = if (vector == null) "向量服务超时或返回空，回退本地词面向量" else null
        return runCatching { fallback?.embed(text) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    /**
     * 批量编码。远端服务只调一次；超时或异常时整批回退本地实现。
     * 返回列表长度始终与 [texts] 一致，算不出的位置是 null。
     */
    suspend fun embedAll(texts: List<String>): List<FloatArray?> {
        if (texts.isEmpty()) return emptyList()
        val now = System.currentTimeMillis()
        if (primary == null || now < disabledUntil) {
            if (primary != null) lastFallbackReason = "向量服务连续失败，熔断中"
            return texts.map { text -> runCatching { fallback?.embed(text) }.getOrNull() }
        }
        val vectors = withContext(Dispatchers.IO) {
            runWithDeadline(timeoutMs * 2) { primary.embedAll(texts) }
        }
        if (vectors != null && vectors.size == texts.size && vectors.any { it != null }) {
            failures = 0
            lastFallbackReason = null
            return vectors
        }
        failures++
        if (failures >= failureThreshold) disabledUntil = now + cooldownMs
        lastFallbackReason = "向量服务批量编码失败，回退本地词面向量"
        return texts.map { text -> runCatching { fallback?.embed(text) }.getOrNull() }
    }

    private fun <T> runWithDeadline(timeout: Long, block: () -> T): T? {
        val future = executor.submit(Callable { runCatching(block).getOrNull() })
        return try {
            future.get(timeout, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            // 中断卡住的实现；线程是守护线程，即使不响应中断也不会拖住进程退出。
            future.cancel(true)
            null
        } catch (_: Exception) {
            future.cancel(true)
            null
        }
    }
}

/**
 * 有界向量缓存：键是「路径 + 版本」，正文改过就自动失效。
 *
 * 只缓存已经算过的记忆，容量固定，不随记忆库增长；没有命中时由调用方决定要不要现算。
 */
internal class MemoryVectorCache(private val maxEntries: Int = 2_048) {
    private val map = object : LinkedHashMap<String, FloatArray>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(file: me.rerere.rikkahub.data.model.MemoryFile): FloatArray? {
        val key = "${file.path}:${file.version}"
        return map[key]
    }

    @Synchronized
    fun put(file: me.rerere.rikkahub.data.model.MemoryFile, vector: FloatArray) {
        if (vector.isEmpty()) return
        map["${file.path}:${file.version}"] = vector
    }

    /** 一条记忆的向量：命中缓存就直接用，否则现算并写入。算不出时返回 null。 */
    suspend fun vectorOf(
        runtime: MemoryEmbeddingRuntime,
        file: me.rerere.rikkahub.data.model.MemoryFile,
    ): FloatArray? {
        get(file)?.let { return it }
        val vector = runtime.embed(file.recallContent) ?: return null
        put(file, vector)
        return vector
    }

    @Synchronized
    fun size(): Int = map.size
}
