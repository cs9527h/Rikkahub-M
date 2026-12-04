package me.rerere.rikkahub.data.ai.memory

import java.text.Normalizer
import java.util.Locale
import kotlin.math.sqrt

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

    override suspend fun embed(text: String): FloatArray? {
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
