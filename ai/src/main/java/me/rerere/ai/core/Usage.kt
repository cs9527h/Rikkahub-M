package me.rerere.ai.core

import kotlinx.serialization.Serializable

@Serializable
data class TokenUsage(
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val cachedTokens: Int = 0,
    val totalTokens: Int = 0,
    /** Anthropic 等服务端写入提示词缓存的 Token；OpenAI 等不回报时为 0。 */
    val cacheWriteTokens: Int = 0,
    /**
     * 推理（思考）Token，是 [completionTokens] 的子集，不是额外增量。
     *
     * 各家的口径不同：OpenAI / Gemini 的 completion 已含推理，Gemini 甚至单独给了 thoughtsTokenCount；
     * Anthropic 的 output_tokens 已含 thinking，但没有独立字段，只能记 0。
     * 计费时用 completion - reasoning 按输出价、reasoning 按推理价，避免同一批 Token 算两次。
     */
    val reasoningTokens: Int = 0,
)

/**
 * 合并同一次请求内的 usage 快照：各字段取最新的非零值。
 * 跨请求（如多轮工具调用的各个步骤）累计请用 [sum]。
 */
fun TokenUsage?.merge(other: TokenUsage): TokenUsage {
    val promptTokens = if (other.promptTokens > 0) {
        other.promptTokens
    } else {
        this?.promptTokens ?: 0
    }
    val completionTokens = if (other.completionTokens > 0) {
        other.completionTokens
    } else {
        this?.completionTokens ?: 0
    }
    val totalTokens = promptTokens + completionTokens
    val cachedTokens = if (other.cachedTokens > 0) {
        other.cachedTokens
    } else {
        this?.cachedTokens ?: 0
    }
    val cacheWriteTokens = if (other.cacheWriteTokens > 0) {
        other.cacheWriteTokens
    } else {
        this?.cacheWriteTokens ?: 0
    }
    val reasoningTokens = if (other.reasoningTokens > 0) {
        other.reasoningTokens
    } else {
        this?.reasoningTokens ?: 0
    }
    return TokenUsage(
        promptTokens = promptTokens,
        completionTokens = completionTokens,
        totalTokens = totalTokens,
        cachedTokens = cachedTokens,
        cacheWriteTokens = cacheWriteTokens,
        reasoningTokens = reasoningTokens,
    )
}

/**
 * 累加多次请求的 usage，每次请求都会按完整上下文计费，因此 prompt 也直接相加。
 */
fun TokenUsage?.sum(other: TokenUsage?): TokenUsage? {
    if (this == null) return other
    if (other == null) return this
    return TokenUsage(
        promptTokens = promptTokens + other.promptTokens,
        completionTokens = completionTokens + other.completionTokens,
        cachedTokens = cachedTokens + other.cachedTokens,
        cacheWriteTokens = cacheWriteTokens + other.cacheWriteTokens,
        reasoningTokens = reasoningTokens + other.reasoningTokens,
        totalTokens = totalTokens + other.totalTokens,
    )
}
