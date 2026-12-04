package me.rerere.rikkahub.data.ai

import me.rerere.ai.provider.ModelPricing

/**
 * 按 Token 桶算一次（或一段汇总）的费用。
 *
 * 各 Provider 的 usage 已经被归一化：promptTokens 包含缓存命中与缓存写入，
 * 所以未命中的输入 = prompt - cached - cacheWrite。两个缓存桶互相重叠或大于 prompt 时
 * 以 0 兜底，宁可少算也不出现负费用。
 *
 * 推理 Token 是 completion 的子集：先把它从输出桶里拆出来，再按推理价单独算，
 * 未配置推理价时退回输出价。这样既不会把同一批 Token 算两次，也不会因为没填推理价而漏算。
 *
 * 缓存两个桶的单价同理：只填了输入/输出价、没填 cacheRead/cacheWrite 的用户占多数，
 * 这时缓存 Token 不能按 0 计费（缓存读不是免费，缓存写通常还比普通输入更贵）。
 * 未配置该桶单价时退回输入价：这是下界而不是近似值，宁可偏高也不把缓存 Token 当免费。
 */
object UsageCost {
    fun of(
        promptTokens: Long,
        completionTokens: Long,
        cachedTokens: Long,
        cacheWriteTokens: Long,
        pricing: ModelPricing,
        reasoningTokens: Long = 0,
    ): Double {
        if (!pricing.isConfigured) return 0.0
        val prompt = promptTokens.coerceAtLeast(0)
        val cached = cachedTokens.coerceIn(0, prompt)
        val cacheWrite = cacheWriteTokens.coerceIn(0, prompt - cached)
        val uncached = prompt - cached - cacheWrite
        val output = completionTokens.coerceAtLeast(0)
        // 缓存桶没填单价时按输入价兜底，见文件头说明
        val cacheReadPrice = if (pricing.cacheReadPerMillion > 0) {
            pricing.cacheReadPerMillion
        } else {
            pricing.inputPerMillion
        }
        val cacheWritePrice = if (pricing.cacheWritePerMillion > 0) {
            pricing.cacheWritePerMillion
        } else {
            pricing.inputPerMillion
        }
        // reasoning 超出 completion 时按 completion 截断，契约见 TokenUsage.reasoningTokens
        val reasoning = reasoningTokens.coerceIn(0, output)
        val visibleOutput = output - reasoning
        val reasoningPrice = if (pricing.reasoningPerMillion > 0) {
            pricing.reasoningPerMillion
        } else {
            pricing.outputPerMillion
        }
        return (
            uncached * pricing.inputPerMillion +
                cached * cacheReadPrice +
                cacheWrite * cacheWritePrice +
                visibleOutput * pricing.outputPerMillion +
                reasoning * reasoningPrice
            ) / 1_000_000.0
    }
}
