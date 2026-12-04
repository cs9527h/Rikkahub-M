package me.rerere.rikkahub.data.ai.memory

import java.text.Normalizer
import java.util.Locale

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
    private val digits = Regex("""(?<![0-9])[+−-]?(?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?:[.:/-][0-9]+)*%?""")
    private val hanTime = Regex("""[〇零一二两三四五六七八九十]{1,4}(?=[年月日号点时分秒])""")
    private val englishNegation = Regex("""\b(?:never|not|no|[a-z]+n['’]t)\b""")
    private val chineseNegation = Regex("""不(?!过|同|错|少|但|仅|管|论|久|断|然)|没(?!事)|无(?:法|需|害|效)|未(?!来|知)|别(?:再|用|吃|喝)""")

    private data class Fact(val text: String) {
        private val canonical = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        private val timeNormalized = hanTime.replace(canonical) { match -> hanNumber(match.value) }
        val normalized = punctuation.replace(timeNormalized, "")
        val numbers = digits.findAll(timeNormalized).map { it.value.replace(",", "").replace('−', '-') }.toList()
        val numberTemplate = punctuation.replace(digits.replace(timeNormalized, ""), "")
        val negated = englishNegation.containsMatchIn(canonical) || chineseNegation.containsMatchIn(canonical)
        val duplicateKey = normalized to numbers
    }

    /**
     * 找出与旧条目完全相同的条目（只忽略标点、大小写、子弹符与 `[stated]` 前缀）。
     *
     * 只处理“同一句话重复写入”的场景：近似但不同的条目仍交给 [findConflicts]，
     * 由模型读原文后决定覆盖还是合并，不在代码里做有损合并。
     */
    fun findDuplicates(incoming: String, existingBody: String): List<Duplicate> {
        val byKey = facts(existingBody).map(::Fact)
            .filter { it.normalized.length >= MIN_DUPLICATE_LENGTH }
            .groupBy { it.duplicateKey }
        if (byKey.isEmpty()) return emptyList()
        return facts(incoming).map(::Fact).mapNotNull { fact ->
            val existing = byKey[fact.duplicateKey]?.firstOrNull() ?: return@mapNotNull null
            Duplicate(existing = existing.text, incoming = fact.text)
        }
    }

    fun findConflicts(incoming: String, existingBody: String): List<Conflict> {
        val incomingFacts = facts(incoming).map(::Fact).filter { it.normalized.length >= 4 }
        if (incomingFacts.isEmpty()) return emptyList()
        val existingFacts = facts(existingBody).map(::Fact).filter { it.normalized.length >= 4 }
        if (existingFacts.isEmpty()) return emptyList()

        val result = mutableListOf<Conflict>()
        for (newFact in incomingFacts) {
            for (oldFact in existingFacts) {
                if (newFact.duplicateKey == oldFact.duplicateKey) continue
                val similarity = similarity(newFact.normalized, oldFact.normalized)
                val reason = explicitConflict(newFact, oldFact, similarity)
                    ?: "表述几乎相同但内容有差异".takeIf { similarity >= NEAR_DUPLICATE_SIMILARITY }
                    ?: continue
                result += Conflict(existing = oldFact.text, incoming = newFact.text, reason = reason)
                if (result.size >= MAX_CONFLICTS) return result
            }
        }
        return result
    }

    /** Compares individual statements so a different bullet cannot supply the note's polarity. */
    internal fun hasContradiction(incoming: String, existingBody: String): Boolean {
        val fact = Fact(incoming)
        return facts(existingBody).map(::Fact).any { old ->
            explicitConflict(fact, old, similarity(fact.normalized, old.normalized)) != null
        }
    }

    private fun explicitConflict(incoming: Fact, existing: Fact, similarity: Double): String? {
        if (similarity >= MIN_SIMILARITY && incoming.negated != existing.negated) {
            return "一条是肯定表述，另一条是否定表述"
        }
        val newNumbers = incoming.numbers
        val oldNumbers = existing.numbers
        val sameTemplate = incoming.numberTemplate.length >= 3 && incoming.numberTemplate == existing.numberTemplate
        if (newNumbers.isNotEmpty() && oldNumbers.isNotEmpty() && newNumbers != oldNumbers &&
            (sameTemplate || similarity >= MIN_SIMILARITY)
        ) {
            return "同一件事的数字不一致"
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
            .map { line -> stated.replace(line, "").substringBefore("<!--").trim() }
            .filter { it.isNotEmpty() }
            .toList()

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

    private fun hanNumber(text: String): String {
        val digits = text.replace('〇', '零').replace('两', '二')
        fun value(char: Char) = "零一二三四五六七八九".indexOf(char)
        if ('十' !in digits) return digits.map(::value).joinToString("")
        val before = digits.substringBefore('十')
        val after = digits.substringAfter('十')
        if (before.length > 1 || after.length > 1 || '十' in after) return text
        return ((before.singleOrNull()?.let(::value) ?: 1) * 10 + (after.singleOrNull()?.let(::value) ?: 0)).toString()
    }
}
