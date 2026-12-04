package me.rerere.rikkahub.data.ai

import me.rerere.ai.core.TokenUsage

/**
 * 缓存读取 / 未命中输入的统一口径（RM-014）。
 *
 * 各供应商回报的字段语义不一样：
 * - OpenAI 兼容接口把命中缓存的输入算进 `prompt_tokens`，单独给 `prompt_tokens_details.cached_tokens`；
 * - Anthropic 给 `cache_read_input_tokens` 与 `cache_creation_input_tokens`，两者都不在未命中输入里；
 * - 有的服务端只给总量，缓存字段缺省为 0。
 *
 * 命中率只用「缓存读取」和「未命中输入」两段算：
 *
 * `命中率 = 缓存读取 ÷ (缓存读取 + 未命中输入)`
 *
 * 缓存写入（cache write）是一次性的写入成本，既不是命中也不是未命中，不能塞进分母，
 * 否则首次请求的命中率会被凭空压低。上下文占用率和命中率是两件事，不要拿
 * `cachedTokens / promptTokens` 冒充命中率（那是「缓存占输入的比例」）。
 */
data class CacheUsage(
    /** 服务端回报的缓存读取 Token。 */
    val cachedTokens: Long,
    /** 命中缓存之外的输入 Token：prompt - cached - cacheWrite，不足 0 时按 0。 */
    val uncachedInputTokens: Long,
    /** 服务端写入提示词缓存的 Token（Anthropic 这类）。 */
    val cacheWriteTokens: Long,
) {
    /** 参与命中率计算的输入总量：缓存读取 + 未命中。 */
    val measuredInputTokens: Long get() = cachedTokens + uncachedInputTokens

    /**
     * 命中率 0..1；没有任何可测输入时为 null（「未上报」，不是 0%）。
     */
    val hitRate: Double?
        get() = measuredInputTokens.takeIf { it > 0 }?.let { cachedTokens.toDouble() / it }

    /** 命中率的百分比文本；未上报时返回 null，由 UI 决定显示什么。 */
    fun hitRatePercent(digits: Int = 1): String? =
        hitRate?.let { String.format("%.${digits}f%%", it * 100) }

    companion object {
        /**
         * 从一次 usage 快照算缓存口径。
         *
         * `cachedTokens` 可能大于 `promptTokens`（个别服务端把缓存读取单独计），
         * 也可能是 0；先把缓存夹到输入总量以内，再算未命中，保证三段加起来不超过输入。
         */
        fun of(promptTokens: Long, cachedTokens: Long, cacheWriteTokens: Long): CacheUsage {
            val cached = cachedTokens.coerceIn(0, promptTokens.coerceAtLeast(0))
            val write = cacheWriteTokens.coerceIn(0, promptTokens.coerceAtLeast(0) - cached)
            val uncached = (promptTokens - cached - write).coerceAtLeast(0)
            return CacheUsage(
                cachedTokens = cached,
                uncachedInputTokens = uncached,
                cacheWriteTokens = write,
            )
        }

        fun of(usage: TokenUsage): CacheUsage = of(
            promptTokens = usage.promptTokens.toLong(),
            cachedTokens = usage.cachedTokens.toLong(),
            cacheWriteTokens = usage.cacheWriteTokens.toLong(),
        )
    }
}

/**
 * 上下文占用：`已用 / 窗口容量`。
 *
 * 和缓存命中率分开算：上下文占用看的是「这一轮把窗口用掉了多少」，
 * 分子是 prompt + completion，分母是模型声明的 context length。
 * 窗口未知（模型被删、供应商没给）时为 null，不拿已用值冒充容量。
 */
data class ContextOccupancy(
    val usedTokens: Int,
    val windowTokens: Int?,
) {
    val fraction: Float?
        get() = windowTokens?.takeIf { it > 0 }?.let { usedTokens.toFloat() / it }

    /** 百分比整数（0..100+），窗口未知为 null。 */
    val percent: Int? get() = fraction?.let { (it * 100).toInt() }
}
