package me.rerere.rikkahub.data.dailyquote

import kotlin.coroutines.cancellation.CancellationException

/**
 * 每日一句的生成循环：生成、判重、必要时最多再来一次。
 *
 * 为什么需要「再来一次」：产品要求去重最近 30 条、且不允许靠事后截断把长句改短。
 * 模型偶尔仍会吐出一句与历史高度相似的话，此时只有两个选择：
 * 把这句重复的话展示出去，或者在同一时段内再生成一次。这里选择后者，并把它限死：
 *
 * - 上限 [MAX_ATTEMPTS] = 2，即每次刷新最多 2 次模型请求；
 * - 只有「与历史重复」或「短到只剩半句」才触发第二次，正常情况第一次就返回；
 * - 两次都不合格就放弃，由调用方保留上一句（失败回退），不做第三次。
 */
internal object DailyQuoteGeneration {
    const val MAX_ATTEMPTS = 2

    data class Result(
        /** 通过判重的句子；全部不合格时为 null。 */
        val text: String?,
        /** 实际发起的生成次数。 */
        val attempts: Int,
        /** 被拒绝的候选，按发生顺序。 */
        val rejected: List<String>,
    ) {
        val accepted: Boolean get() = text != null
    }

    /**
     * @param history 最近已展示过的句子（最多 30 条），用于判重与提示词规避。
     * @param generate 实际生成；参数分别是「需要避开的句子」与「上一次被拒的句子」。
     */
    internal suspend fun generateAcceptedQuote(
        history: List<String>,
        maxAttempts: Int = MAX_ATTEMPTS,
        generate: suspend (avoid: List<String>, retryFor: String?) -> String,
    ): Result {
        val avoid = history.filter { it.isNotBlank() }.takeLast(DailyQuoteDedup.PROMPT_HISTORY)
        val rejected = mutableListOf<String>()
        var attempts = 0
        while (attempts < maxAttempts) {
            attempts += 1
            val candidate = try {
                generate(avoid + rejected, rejected.lastOrNull())
            } catch (cancelled: CancellationException) {
                throw cancelled
            }
            val trimmed = candidate.trim()
            if (trimmed.isEmpty()) continue
            if (DailyQuoteDedup.isDuplicate(trimmed, history)) {
                rejected += trimmed
                continue
            }
            if (DailyQuoteLength.contentCharCount(trimmed) < DailyQuoteLength.MIN_CONTENT_CHARS) {
                rejected += trimmed
                continue
            }
            return Result(trimmed, attempts, rejected.toList())
        }
        return Result(null, attempts, rejected.toList())
    }
}
