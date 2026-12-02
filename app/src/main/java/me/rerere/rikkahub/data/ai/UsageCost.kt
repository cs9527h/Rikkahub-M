package me.rerere.rikkahub.data.ai

import me.rerere.ai.provider.ModelPricing

/**
 * 按 Token 桶算一次（或一段汇总）的费用。
 *
 * 各 Provider 的 usage 已经被归一化：promptTokens 包含缓存命中与缓存写入，
 * 所以未命中的输入 = prompt - cached - cacheWrite。两个缓存桶互相重叠或大于 prompt 时
 * 以 0 兜底，宁可少算也不出现负费用。
 */
object UsageCost {
    fun of(
        promptTokens: Long,
        completionTokens: Long,
        cachedTokens: Long,
        cacheWriteTokens: Long,
        pricing: ModelPricing,
    ): Double {
        if (!pricing.isConfigured) return 0.0
        val prompt = promptTokens.coerceAtLeast(0)
        val cached = cachedTokens.coerceIn(0, prompt)
        val cacheWrite = cacheWriteTokens.coerceIn(0, prompt - cached)
        val uncached = prompt - cached - cacheWrite
        val output = completionTokens.coerceAtLeast(0)
        return (
            uncached * pricing.inputPerMillion +
                cached * pricing.cacheReadPerMillion +
                cacheWrite * pricing.cacheWritePerMillion +
                output * pricing.outputPerMillion
            ) / 1_000_000.0
    }
}
