package me.rerere.ai.ui

/**
 * 一条消息的 Token 用量从哪来。
 *
 * 三态必须和界面一一对应：[Provider] 才允许显示成精确值，[Estimated] 必须带估算标记，
 * [Unavailable] 就什么都不显示，不能补 0、也不能把估算混进真实口径。
 */
enum class TokenUsageSource {
    /** Provider 在响应里回报的真实 usage（各字段口径见 [me.rerere.ai.core.TokenUsage]） */
    Provider,

    /** 本地按文本估算，只求量级正确，和服务端计费口径无关 */
    Estimated,

    /** 既没有回报也估不出来（例如纯图片回复、空回复） */
    Unavailable,
}

/**
 * 用量来源判定结果。
 *
 * [estimatedTokens] 只在 [TokenUsageSource.Estimated] 时有值：本地估算的输出 Token。
 * Provider 的真实数字留在 [UIMessage.usage] / [UIMessage.lastUsage] 上，这里不复制、不改写，
 * 所以「真实 usage 路径」的数值不受估算逻辑影响。
 */
data class MessageUsageSource(
    val source: TokenUsageSource,
    /** 仅 [TokenUsageSource.Estimated] 时有值 */
    val estimatedTokens: Int? = null,
)

/**
 * 判定这条消息该按哪种来源显示用量：真实回报优先，其次本地估算，最后不可用。
 *
 * 只有 Provider 完全没给 usage 时才走估算分支；只要 [UIMessage.usage] 或 [UIMessage.lastUsage]
 * 有一个非空，就认定这就是真实值，绝不拿估算覆盖或补齐其中缺失的字段。
 */
fun UIMessage.resolveUsageSource(): MessageUsageSource = when {
    usage != null || lastUsage != null -> MessageUsageSource(TokenUsageSource.Provider)
    else -> estimateOutputTokens()
        ?.let { MessageUsageSource(TokenUsageSource.Estimated, it) }
        ?: MessageUsageSource(TokenUsageSource.Unavailable)
}

/**
 * 估算这条消息**自己产出**的 Token：正文、推理、工具调用参数（含服务端工具入参）。
 *
 * 工具结果、图片/视频/音频/文档是二进制或引用，没有对应的本地文本，一律不计，
 * 宁可少估也不假装精确。全部内容都估不出 Token 时返回 null（交给
 * [TokenUsageSource.Unavailable]），不要返回 0——0 是 Provider 明确回报的合法值。
 */
fun UIMessage.estimateOutputTokens(): Int? {
    val estimated = parts.sumOf { part ->
        when (part) {
            is UIMessagePart.Text -> estimateTokenCount(part.text)
            is UIMessagePart.Reasoning -> estimateTokenCount(part.reasoning)
            is UIMessagePart.Tool -> estimateTokenCount(part.input)
            is UIMessagePart.ServerTool -> estimateTokenCount(part.input?.toString().orEmpty())
            else -> 0
        }
    }
    return estimated.takeIf { it > 0 }
}

/**
 * 按字符类别粗估一段文本的 Token 数。
 *
 * 各家的分词器词表不同（OpenAI 的 tiktoken、Anthropic、Gemini 都不一样），本地内置一套词表
 * 既装不下也不准，所以这里只追求三个性质：**可解释、单调、量级正确**。
 *
 * 权重（每 1000 字符折算的千分之一 Token，最后向上取整）：
 * - 中日韩表意文字、假名、谚文：1 字 ≈ 1 Token。主流 BPE 词表对 CJK 大致是 0.6~1.5 Token/字，
 *   中文按 1:1 取整最简单，也最接近实测上限；
 * - ASCII 字母数字：4 字符 ≈ 1 Token，接近英文自然语言的常见比值；
 * - 代码块（``` 围起来的区域）里的字母数字：3 字符 ≈ 1 Token。代码里短标识符和标点多，
 *   同样的字符数比散文更碎，所以单独加权；
 * - 其它 ASCII 标点：2 字符 ≈ 1 Token；
 * - 其它 Unicode（emoji、拉丁扩展等）：1 字符 ≈ 0.6 Token，代理对按两个字符累计；
 * - 空白不计：BPE 一般把空格并进相邻词，单独数会系统性高估。
 *
 * 已知偏差：CJK 与 emoji 偏保守（估高），很长的重复串会被 BPE 合并而估低。
 * 这些都不影响「标注为估算」这件事本身——界面上估算值始终带 ≈ 标记，不会冒充真实用量。
 */
fun estimateTokenCount(text: String): Int {
    if (text.isEmpty()) return 0
    var milliTokens = 0L
    var inFence = false
    var atLineStart = true
    var index = 0
    while (index < text.length) {
        val char = text[index]
        // 代码围栏必须独占行首才算，避免把正文里的行内 ``` 当成代码块
        if (atLineStart && text.startsWith(CODE_FENCE, index)) {
            inFence = !inFence
            atLineStart = false
            index += CODE_FENCE.length
            continue
        }
        if (!char.isWhitespace()) {
            milliTokens += weightOf(char, inCode = inFence)
        }
        atLineStart = char == '\n'
        index++
    }
    // 向上取整：只要有内容就至少 1 Token，绝不因为取整变成 0
    return ((milliTokens + MILLI_PER_TOKEN - 1) / MILLI_PER_TOKEN).toInt()
}

private fun weightOf(char: Char, inCode: Boolean): Int = when {
    char.isCjk() -> CJK_MILLI
    char.code < ASCII_LIMIT -> when {
        char.isLetterOrDigit() -> if (inCode) CODE_ASCII_MILLI else ASCII_MILLI
        else -> SYMBOL_MILLI
    }
    else -> OTHER_MILLI
}

private fun Char.isCjk(): Boolean {
    val code = code
    return code in 0x3040..0x30FF || // 平假名、片假名
        code in 0x3400..0x4DBF || // CJK 扩展 A
        code in 0x4E00..0x9FFF || // CJK 基本区
        code in 0xAC00..0xD7AF || // 谚文音节
        code in 0xF900..0xFAFF || // CJK 兼容表意文字
        code in 0x20000..0x2FA1F // CJK 扩展 B 及以后（代理对不会被这里命中，见文档）
}

private const val CODE_FENCE = "```"
private const val MILLI_PER_TOKEN = 1000
private const val CJK_MILLI = 1000
private const val ASCII_MILLI = 250
private const val CODE_ASCII_MILLI = 334
private const val SYMBOL_MILLI = 500
private const val OTHER_MILLI = 600
private const val ASCII_LIMIT = 0x80
