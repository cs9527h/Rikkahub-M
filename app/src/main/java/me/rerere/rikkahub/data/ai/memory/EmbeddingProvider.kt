package me.rerere.rikkahub.data.ai.memory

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

    /**
     * 查询向量。默认走同步 [embed]（离线实现）；远端实现覆盖成 suspend 的带超时请求。
     */
    suspend fun embedQuery(text: String): FloatArray? = embed(text)

    /**
     * 批量文档向量，顺序与入参严格对应；某项返回 null 表示这条没有可用向量。
     * 默认逐条调用 [embed]，远端实现一次请求批量编码。
     */
    suspend fun embedDocuments(texts: List<String>): List<FloatArray?> = texts.map { embed(it) }

    /** 向量维度；同一次召回里记忆向量与查询向量必须同维度。 */
    val dimension: Int

    /**
     * 该来源的相似度准入阈值。
     *
     * 真 embedding（MiniLM 一类）同义改写通常 0.65~0.85，沿用 [MemoryVectorIndex.MIN_COSINE] 0.62 合适；
     * 本地词面哈希向量的分值整体偏低，若沿用 0.62 这条路径几乎永远不触发，等于没接。
     */
    val minCosine: Float get() = MemoryVectorIndex.MIN_COSINE
}
