package me.rerere.rikkahub.data.dailyquote

import java.util.Locale

/**
 * 每日一句的去重：最近 [HISTORY_LIMIT] 条内的重复与「高度相似」都要挡住。
 *
 * 去重口径分两层：
 * 1. 规范化后完全相同 —— 直接判定重复；
 * 2. 字符二元组（bigram）的 Jaccard 相似度 —— 挡住「换一两个词的同一句话」，
 *    例如「相信自己，你可以的」与「相信自己，你一定可以的」。
 *
 * 用 bigram 而不是调用 embedding：每天只生成一两句，本地计算足够，
 * 也不为了一句去重额外发一次模型请求。
 */
internal object DailyQuoteDedup {
    /** 保留最近多少条用于去重（产品要求：最近 30 条）。 */
    const val HISTORY_LIMIT = 30

    /** 写进提示词的条数：够模型避开，又不至于让提示词变长。 */
    const val PROMPT_HISTORY = 8

    /**
     * 相似度阈值：0.55 既能挡住「换一两个词的同一句」，也把「同一句式只换末尾一个词」
     * （例如「今天也要好好吃饭 / 今天也要好好睡觉」）当作需要换角度的重复——
     * 产品明确要求避免重复鸡汤，这种同形套话正是它要挡的东西。
     */
    const val SIMILARITY_THRESHOLD = 0.55

    /** 少于这么多个 bigram 时相似度不可靠，只做完全相同判断。 */
    private const val MIN_SHINGLES = 3

    /** 包含判定的最短长度：太短的句子互相包含没有意义（「早安」会命中一切）。 */
    private const val MIN_CONTAINS_CHARS = 6

    fun normalize(text: String): String = text.lowercase(Locale.ROOT)
        .filter { it.isLetterOrDigit() }

    fun shingles(text: String): Set<String> {
        val normalized = normalize(text)
        if (normalized.length < 2) return normalized.map { it.toString() }.toSet()
        return (0 until normalized.length - 1)
            .map { normalized.substring(it, it + 2) }
            .toSet()
    }

    fun similarity(a: String, b: String): Double {
        val left = shingles(a)
        val right = shingles(b)
        if (left.isEmpty() || right.isEmpty()) return 0.0
        val shared = left.count { it in right }
        val union = left.size + right.size - shared
        return if (union == 0) 0.0 else shared.toDouble() / union
    }

    /** 与历史任一条完全相同或高度相似即视为重复。 */
    fun isDuplicate(
        candidate: String,
        history: List<String>,
        threshold: Double = SIMILARITY_THRESHOLD,
    ): Boolean {
        val normalized = normalize(candidate)
        if (normalized.isEmpty()) return false
        for (previous in history) {
            if (previous.isBlank()) continue
            val previousNormalized = normalize(previous)
            if (previousNormalized == normalized) return true
            // 一方是另一方的前缀/扩写：这类「加个尾巴」的改写 Jaccard 往往不够高，单独判一次
            val shorter = minOf(normalized.length, previousNormalized.length)
            if (shorter >= MIN_CONTAINS_CHARS &&
                (normalized.contains(previousNormalized) || previousNormalized.contains(normalized))
            ) {
                return true
            }
            val left = shingles(candidate)
            val right = shingles(previous)
            if (left.size < MIN_SHINGLES || right.size < MIN_SHINGLES) continue
            if (similarity(candidate, previous) >= threshold) return true
        }
        return false
    }

    /** 追加一条并只保留最近 [limit] 条；完全重复的旧条目先移除，避免历史里堆同一句。 */
    fun record(
        history: List<String>,
        text: String,
        limit: Int = HISTORY_LIMIT,
    ): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return history.takeLast(limit)
        val normalized = normalize(trimmed)
        val kept = history.filter { normalize(it) != normalized }
        return (kept + trimmed).takeLast(limit)
    }
}
