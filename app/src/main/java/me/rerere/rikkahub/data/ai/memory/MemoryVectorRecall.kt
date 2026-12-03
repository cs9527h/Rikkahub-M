package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.model.MemoryFile
import kotlin.math.sqrt

/**
 * RM-038：向量召回的最小实现（关键词 + 向量混合，离线时回退纯关键词）。
 *
 * 设计约束：
 * - 这里**不**自己产生向量，也不联网。向量由调用方（未来的 embedding Provider / 本地模型）算好后
 *   连同它对应的 [MemoryFile.version] 一起放进 [MemoryVectorIndex]。没有向量时索引为空，
 *   `MemoryRecallEngine.rank` 的 `vectors` 传 null，检索与今天完全一致——这就是「离线回退」。
 * - 向量带版本号：记忆正文改过之后 `version` 就变，旧向量自动失效，不会拿过期语义去召回。
 * - 阈值 [MIN_COSINE] 存在的意义是「宁可不给，也不要给错」：低于阈值的相似度不能把一条与问题
 *   无关的记忆塞进上下文，否则会挤掉真正命中的关键词结果。
 */
internal data class MemoryVector(
    /** 生成这条向量时 [MemoryFile.version] 的值 */
    val fileVersion: String,
    val values: FloatArray,
) {
    // FloatArray 是引用类型，data class 自动生成的 equals 会退化成引用比较，这里显式给语义比较，
    // 让用例可以断言「写入的向量确实是这条」。
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MemoryVector) return false
        return fileVersion == other.fileVersion && values.contentEquals(other.values)
    }

    override fun hashCode(): Int = 31 * fileVersion.hashCode() + values.contentHashCode()
}

/**
 * 按记忆路径保存向量的索引。线程安全由调用方保证（当前只在召回计算里读）。
 *
 * @param entries 路径 → 向量
 * @param minCosine 低于这条余弦相似度的向量结果不参与合并
 */
internal class MemoryVectorIndex(
    private val entries: Map<String, MemoryVector> = emptyMap(),
    private val minCosine: Float = MIN_COSINE,
) {
    val size: Int get() = entries.size

    /** 这条记忆当前有效的向量与查询的相似度；没有、过期、维度不符或低于阈值时返回 null。 */
    fun similarityOf(file: MemoryFile, queryVector: FloatArray): Float? {
        if (file.isOutdated || file.isDeleted) return null
        val vector = entries[file.path] ?: return null
        // 正文改过就作废：旧向量描述的是旧内容
        if (vector.fileVersion != file.version) return null
        val cosine = cosineSimilarity(vector.values, queryVector) ?: return null
        return cosine.takeIf { it >= minCosine }
    }

    /**
     * 这批记忆里所有达到阈值的相似度，键是 [MemoryFile.path]。
     *
     * 已删除、已标记过时、向量过期的一律不返回——它们本来就不参与召回，向量路径也不能例外。
     */
    fun similarities(files: List<MemoryFile>, queryVector: FloatArray): Map<String, Float> {
        if (entries.isEmpty() || queryVector.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, Float>()
        for (file in files) {
            val similarity = similarityOf(file, queryVector) ?: continue
            // 同一路径只取第一次出现的文件，避免重复项把结果撑大（不用 putIfAbsent，避免 API 级别依赖）
            if (!out.containsKey(file.path)) out[file.path] = similarity
        }
        return out
    }

    companion object {
        /**
         * 合并阈值。
         *
         * 0.62 的选择依据：同一主题的不同说法在常见中文 embedding 上通常落在 0.65~0.85，
         * 而「都跟手机有关」这类泛相关一般在 0.4~0.55。取 0.62 让同义表达能进、泛相关不进。
         * 用例 `vectorBelowThresholdDoesNotSurface` 锁住这条线。
         */
        const val MIN_COSINE = 0.62f

        /** 关键词已经命中的记忆，向量相似度作为加分而不是决定项。 */
        const val KEYWORD_VECTOR_BOOST = 20f

        /**
         * 纯向量命中（关键词完全没命中）的分值上限，最终得分 = 相似度 × 该系数，落在 4~7 分。
         *
         * 之所以压到 `MIN_SCORE`(8) 以下：关键词强命中的最低分就是 8，向量补充项必须永远排在
         * 明确命中的记忆之后，只在结果里占剩下的位置。若给到 60~100 分，一条「语义相近」的记忆
         * 会把真正命中的那条挤出上下文，这正是要避免的误召回。
         */
        const val VECTOR_ONLY_SCALE = 7f

        /**
         * 融合后纯向量命中的 stage。
         *
         * 关键词引擎已经占用 1（原句/标题）、2（标题强命中）、3（正文命中）、4（宽泛问题兜底）、
         * 5（弱命中兜底），所以向量独占 6，避免在日志和决策记录里和关键词命中混淆。
         */
        const val VECTOR_STAGE = 6

        fun reasonOf(similarity: Float): String =
            "vector:" + String.format(java.util.Locale.ROOT, "%.3f", similarity)
    }
}

/**
 * 余弦相似度。
 *
 * 维度不同、任一侧全零时返回 null：这不是「不相似」，而是「算不了」，不能当成 0 参与排序，
 * 否则一条维度写错的向量会静默变成「相似度最低」而不是被忽略。
 */
internal fun cosineSimilarity(a: FloatArray, b: FloatArray): Float? {
    if (a.isEmpty() || b.isEmpty() || a.size != b.size) return null
    var dot = 0.0
    var normA = 0.0
    var normB = 0.0
    for (i in a.indices) {
        val x = a[i]
        val y = b[i]
        // NaN / 无穷说明向量本身坏了，直接判为算不了
        if (!x.isFinite() || !y.isFinite()) return null
        dot += x.toDouble() * y.toDouble()
        normA += x.toDouble() * x.toDouble()
        normB += y.toDouble() * y.toDouble()
    }
    if (normA <= 0.0 || normB <= 0.0) return null
    val cosine = dot / (sqrt(normA) * sqrt(normB))
    if (!cosine.isFinite()) return null
    return cosine.toFloat().coerceIn(-1f, 1f)
}
