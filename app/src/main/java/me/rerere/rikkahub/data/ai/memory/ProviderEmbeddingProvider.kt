package me.rerere.rikkahub.data.ai.memory

import me.rerere.ai.provider.EmbeddingGenerationParams
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderSetting

/**
 * RM-038：把用户已配置的 OpenAI 兼容供应商当作真实 embedding 来源。
 *
 * 与 [LocalDeterministicEmbeddingProvider] 的分工：
 * - 本实现调用供应商的 `/embeddings`（`Provider.generateEmbedding`），是真正的语义向量；
 * - 失败一律返回 null，由 [me.rerere.rikkahub.data.repository.MemoryRepository] 逐字节回退到
 *   纯关键词召回。未配置 Key、断网、401、5xx、返回体缺 `embedding` 都走这条回退，绝不抛异常打断聊天。
 *
 * 维度由服务端决定，不在本地假设：调用方按实际返回长度对齐记忆向量，长度不一致的条目直接跳过。
 */
class ProviderEmbeddingProvider(
    private val provider: Provider<ProviderSetting.OpenAI>,
    private val setting: ProviderSetting.OpenAI,
    private val model: Model,
) : EmbeddingProvider {

    /** 服务端决定维度：调用方以实际返回长度为准，这里不参与计算。 */
    override val dimension: Int = 0

    /** 真语义向量的准入阈值沿用 [MemoryVectorIndex.MIN_COSINE]。 */
    override val minCosine: Float = MemoryVectorIndex.MIN_COSINE

    override suspend fun embed(text: String): FloatArray? {
        val input = text.trim()
        if (input.isEmpty()) return null
        val result = runCatching {
            provider.generateEmbedding(
                setting,
                EmbeddingGenerationParams(model = model, input = listOf(input)),
            )
        }.getOrNull() ?: return null
        val vector = result.embeddings.firstOrNull() ?: return null
        val array = vector.toFloatArray()
        return array.takeIf { it.isNotEmpty() && it.all { value -> value.isFinite() } }
    }
}
