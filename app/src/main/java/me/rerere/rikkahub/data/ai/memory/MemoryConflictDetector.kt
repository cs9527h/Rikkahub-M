package me.rerere.rikkahub.data.ai.memory

/**
 * 记忆写入前的轻量冲突检查。
 *
 * 不调用模型、不做语义推断，只用可解释的文本规则找出「很可能在说同一件事，但结论不同」的旧条目：
 * - 一条肯定、一条否定（喜欢 / 不喜欢、支持 / 不支持、not）；
 * - 两边都有数字但数字不同（预算 500 / 预算 800）；
 * - 去掉标点后字符二元组高度重合，却仍不是同一句。
 *
 * 命中时由调用方拒绝本次追加，并把旧条目和版本回给模型，让它先读再决定覆盖还是合并，
 * 避免一次 append 悄悄留下互相矛盾的两条事实。这里宁可漏报，也不把普通的不同偏好当成冲突。
 */
object MemoryConflictDetector {
    data class Conflict(
        val existing: String,
        val incoming: String,
        val reason: String,
    )

    /** 与旧条目规范化后完全相同的条目：写入前直接拦下，避免同一事实存两份。 */
    data class Duplicate(
        val existing: String,
        val incoming: String,
    )

    private const val MIN_SIMILARITY = 0.55
    private const val NEAR_DUPLICATE_SIMILARITY = 0.85
    private const val MAX_CONFLICTS = 5

    /**
     * 规范化后短于这个长度的条目不参与重复判定，避免“ok”这类短句互相吞掉。
     *
     * 中文实义条目三个字很常见（“事实2”“住北京”），门槛设 4 会把它们漏掉；
     * 这里是逐字规范化后的完全相等判定，不是近似匹配，3 个字仍然安全。
     */
    private const val MIN_DUPLICATE_LENGTH = 3

    private val bullet = Regex("""^\s*(?:[-*+]|\d+[.)])\s+""")
    private val stated = Regex("""^\[stated]\s*""", RegexOption.IGNORE_CASE)
    private val punctuation = Regex("""[\p{P}\p{S}\s]+""")
    private val digits = Regex("""\d+(?:\.\d+)?""")
    private val negations = listOf("不", "没", "无", "未", "别", "never", "not", "no ", "don't", "doesn't", "isn't")

    /**
     * 找出与旧条目完全相同的条目（只忽略标点、大小写、子弹符与 `[stated]` 前缀）。
     *
     * 只处理“同一句话重复写入”的场景：近似但不同的条目仍交给 [findConflicts]，
     * 由模型读原文后决定覆盖还是合并，不在代码里做有损合并。
     */
    fun findDuplicates(incoming: String, existingBody: String): List<Duplicate> {
        val existingFacts = facts(existingBody)
        if (existingFacts.isEmpty()) return emptyList()
        val byNormalized = existingFacts
            .map { it to normalize(it) }
            .filter { it.second.length >= MIN_DUPLICATE_LENGTH }
            .groupBy({ it.second }, { it.first })
        if (byNormalized.isEmpty()) return emptyList()
        val result = mutableListOf<Duplicate>()
        for (fact in facts(incoming)) {
            val normalized = normalize(fact)
            if (normalized.length < MIN_DUPLICATE_LENGTH) continue
            val existing = byNormalized[normalized]?.firstOrNull() ?: continue
            result += Duplicate(existing = existing, incoming = fact)
        }
        return result
    }

    fun findConflicts(incoming: String, existingBody: String): List<Conflict> {
        val incomingFacts = facts(incoming)
        if (incomingFacts.isEmpty()) return emptyList()
        val existingFacts = facts(existingBody)
        if (existingFacts.isEmpty()) return emptyList()

        val result = mutableListOf<Conflict>()
        for (newFact in incomingFacts) {
            val normalizedNew = normalize(newFact)
            if (normalizedNew.length < 4) continue
            for (oldFact in existingFacts) {
                val normalizedOld = normalize(oldFact)
                if (normalizedOld.length < 4) continue
                if (normalizedNew == normalizedOld) continue
                val similarity = similarity(normalizedNew, normalizedOld)
                // 两边都带数字时，字符差异会集中在数字本身，允许更低的整体相似度。
                val bothHaveNumbers = numbers(newFact).isNotEmpty() && numbers(oldFact).isNotEmpty()
                val threshold = if (bothHaveNumbers) 0.35 else MIN_SIMILARITY
                if (similarity < threshold) continue

                val reason = conflictReason(newFact, oldFact, similarity) ?: continue
                result += Conflict(existing = oldFact, incoming = newFact, reason = reason)
                if (result.size >= MAX_CONFLICTS) return result
            }
        }
        return result
    }

    private fun conflictReason(incoming: String, existing: String, similarity: Double): String? {
        if (hasNegation(incoming) != hasNegation(existing)) {
            return "一条是肯定表述，另一条是否定表述"
        }
        val newNumbers = numbers(incoming)
        val oldNumbers = numbers(existing)
        if (newNumbers.isNotEmpty() && oldNumbers.isNotEmpty() && newNumbers != oldNumbers) {
            return "同一件事的数字不一致"
        }
        if (similarity >= NEAR_DUPLICATE_SIMILARITY) {
            return "表述几乎相同但内容有差异"
        }
        return null
    }

    /** 只取正文里的条目行；标题、注释、空行不参与比较。 */
    internal fun facts(text: String): List<String> =
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filterNot { it.startsWith("#") || it.startsWith("<!--") || it.startsWith("```") }
            .map { line -> bullet.replace(line, "") }
            .map { line -> stated.replace(line, "").trim() }
            .filter { it.isNotEmpty() }
            .toList()

    internal fun normalize(text: String): String =
        punctuation.replace(text.lowercase(), "")

    internal fun hasNegation(text: String): Boolean {
        val lower = text.lowercase()
        return negations.any { lower.contains(it) }
    }

    internal fun numbers(text: String): List<String> =
        digits.findAll(text).map { it.value.trimEnd('.') }.toList()

    internal fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.length < 2 || b.length < 2) return 0.0
        val aGrams = bigrams(a)
        val bGrams = bigrams(b)
        if (aGrams.isEmpty() || bGrams.isEmpty()) return 0.0
        val intersection = aGrams.count { it in bGrams }
        val union = aGrams.size + bGrams.size - intersection
        return if (union == 0) 0.0 else intersection.toDouble() / union
    }

    private fun bigrams(text: String): Set<String> =
        (0 until text.length - 1).mapTo(HashSet()) { text.substring(it, it + 2) }
}
