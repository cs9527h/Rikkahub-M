package me.rerere.rikkahub.data.ai.memory

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tools.MemoryToolNames
import me.rerere.rikkahub.data.model.MemoryFile
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

// Android 8.0（API 26）的 java.util.regex 不认脚本属性写法 `\p{IsHan}`，在
// Pattern.<clinit>/<init> 阶段直接抛 PatternSyntaxException: U_ILLEGAL_ARGUMENT_ERROR，
// 召回第一次解析查询就崩（RM-065 的 API 26 取证用例 ProjectMemoryLibraryTest 就是在这里挂的）。
// 改成显式的 BMP 汉字区间：命中集合与 script=Han 的常用部分一致，且不依赖系统 ICU 属性表。
// 增补平面（Ext-B 起）的汉字不在 BMP 区间里，会落到第二分支的 \p{L}：只会少了「首字即大字符」的
// 二元组切分，不会崩；要做到完全等价需要代理对写法，超出这次修复范围。
private const val HAN_RANGES =
    "\\u2E80-\\u2EFF\\u3005\\u3007\\u3021-\\u3029\\u3038-\\u303B" +
        "\\u3400-\\u4DBF\\u4E00-\\u9FFF\\uF900-\\uFAFF"

private val words = Regex("[$HAN_RANGES]+|(?:(?![$HAN_RANGES])[\\p{L}\\p{M}\\p{N}_-])+")
private val stopWords = setOf("the", "and", "for", "what", "how", "can", "you", "that", "with", "about", "this",
    "我的", "你的", "什么", "怎么", "一下", "这个", "那个", "我想", "帮我", "知道", "是否", "之前", "现在")

internal fun recallTerms(query: String): Set<String> =
    words.findAll(query.take(2_000).normalizedRecallText()).flatMap { match ->
        val text = match.value
        if (Character.UnicodeScript.of(text[0].code) == Character.UnicodeScript.HAN && text.length >= 2) {
            text.windowed(2).asSequence()
        } else {
            sequenceOf(text)
        }
    }.filter { it.length >= 2 && it !in stopWords }.distinct().take(48).toSet()

internal fun String.normalizedRecallText(): String =
    Normalizer.normalize(this, Normalizer.Form.NFKC).lowercase(Locale.ROOT)

internal data class MemoryMatch(
    /** 标题、路径、别名的命中次数 */
    val headingHits: Int,
    /** 正文命中次数 */
    val bodyHits: Int,
    /** 查询原句出现在标题或正文里 */
    val phrase: Boolean,
) {
    val score: Int get() = headingHits * 6 + bodyHits * 2

    /**
     * 一条记忆值不值得召回。
     *
     * 旧实现只要有一个共同词就算命中，于是“阅读软件”会匹配到所有带“阅读”两字的记忆。
     * 现在要求至少两个不同关键词，或者整句出现/标题命中加一个正文佐证。
     */
    val relevant: Boolean
        get() = phrase ||
            headingHits >= 1 && headingHits + bodyHits >= 2 ||
            bodyHits >= 3
}

internal fun memoryMatch(file: MemoryFile, terms: Set<String>, query: String = ""): MemoryMatch {
    val heading = listOf(file.title, file.description, file.path, file.aliases.joinToString(" "))
        .joinToString(" ").lowercase(Locale.ROOT)
    val body = file.recallBody.lowercase(Locale.ROOT)
    var headingHits = 0
    var bodyHits = 0
    for (term in terms) {
        val inHeading = term in heading
        val inBody = !inHeading && term in body
        if (inHeading) headingHits++
        if (inBody) bodyHits++
    }
    val phrase = query.trim().lowercase(Locale.ROOT).let {
        it.length >= 4 && (it in heading || it in body)
    }
    return MemoryMatch(headingHits, bodyHits, phrase)
}

@Serializable
internal data class RecallExcerpt(val path: String, val content: String)

/** 单条记忆一次最多注入多少字符（不含路径开销）。 */
private const val MAX_EXCERPT_CHARS = 1_250

/**
 * 把召回到的记忆文件裁成一段注入正文。
 *
 * [query] 为空时保持旧行为：取正文开头的 [MAX_EXCERPT_CHARS] 字符。偏好文件属于这一条——
 * 它每轮都算相关，不该被某一轮的问题筛掉。
 *
 * [query] 非空时按条目挑行，见 [RecallEntryFocus]：生产里的记忆文件按领域落盘
 * （`/topics/food.md`、`/topics/schedule.md`…），随整理不断追加，一个文件里常常并排着
 * 同一领域下多条互不相干的事实，直接把开头 1 250 字符塞进请求会同时带来「串味」和「截断」。
 */
internal fun recallExcerpts(
    files: List<MemoryFile>,
    maxChars: Int = 4_000,
    query: String = "",
): List<RecallExcerpt> = recallExcerpts(files, maxChars, RecallEntryFocus.of(query))

/**
 * [RecallEntryFocus] 已经算好时的入口：多文件、多作用域注入一轮里只需要分析一次查询，
 * 不必为每条记忆重新切词（顺带让「同一轮注入里所有文件用同一份焦点」成为明确语义）。
 */
internal fun recallExcerpts(
    files: List<MemoryFile>,
    maxChars: Int,
    focus: RecallEntryFocus?,
): List<RecallExcerpt> {
    var remaining = maxChars
    val seen = HashSet<String>()
    return files.mapNotNull { file ->
        if (remaining < 60) return@mapNotNull null
        val source = file.recallBody.trim()
        if (source.isBlank()) return@mapNotNull null
        val allowance = minOf(MAX_EXCERPT_CHARS, remaining - file.path.length - 20)
        if (allowance <= 0) return@mapNotNull null
        val picked = if (focus == null) source else focus.select(source, allowance)
        val text = picked.take(allowance).trimEnd().trimEnd { it.isHighSurrogate() }
        if (text.isBlank()) return@mapNotNull null
        // 相同正文在多个主题/历史文件里重复时只给模型一份，避免 Token 和前缀抖动。
        if (!seen.add(sha256(text))) return@mapNotNull null
        remaining -= text.length + file.path.length + 20
        RecallExcerpt(file.path, text)
    }
}

/**
 * 召回命中一个记忆文件之后，正文里到底挑哪几行注入。
 *
 * 两个真实缺陷（都可以在同一份文件上复现，不需要任何评测语料）：
 *
 * 1. **截断**：旧实现无条件取正文开头的 1 250 字符。记忆文件是追加写入的，答案条目排在
 *    1 250 字符之后就永远进不了上下文——检索说「命中了 /topics/food.md」，模型还是看不到
 *    那条事实，等于没召回。
 * 2. **串味**：同一文件里与当前问题无关的条目一起被注入，既占 Token 预算（多文件时会把
 *    真正命中的文件挤出预算），也会让模型把别的事实当成这一问的背景。
 *
 * 判定只用通用词面（与召回同一套 `recallTerms` + 同义扩展 + 实词字），不做「某条查询 →
 * 某个文件/条目」的映射：命中块按原顺序保留，标题块作为语境一并留下，超预算时先丢分数
 * 最低、位置最靠后的块；一个块都命中不到时原样返回整段（换了一种说法、词面对不上的场景
 * 保持旧行为，不会清空正文）。
 */
internal class RecallEntryFocus private constructor(
    private val terms: Set<String>,
    private val expanded: Set<String>,
    private val contentChars: Set<Char>,
) {
    fun select(source: String, allowance: Int): String {
        // 按「空行分隔的块」挑，而不是按行：一条事实可能被写成标题行 + 说明行，
        // 逐行挑会把说明行当无关内容丢掉（表现为「文件命中了，但注入里没有那句话」）。
        // 整段只有一个块时没有可挑的边界，原样返回。
        val blocks = blocksOf(source)
        if (blocks.size < 2) return source
        val scored = blocks.mapIndexed { index, block ->
            index to block.lines().sumOf { score(it.normalizedRecallText()) }
        }
        val best = scored.maxOf { it.second }
        // 一条块至少要命中一个原词/扩展词（3 分）才算证据；纯实词字重合单独不足以选中。
        if (best < 3) return source
        val threshold = maxOf(3, best / 3)
        // 用 TreeSet 保留文档顺序，同时需要可变（后面要补标题块、超预算要逐个丢）：
        // kotlin.collections 里 toSortedSet() 返回只读的 SortedSet，排序集合的构造走 sortedSetOf()。
        val keep = sortedSetOf<Int>()
        scored.forEach { if (it.second >= threshold) keep += it.first }
        if (keep.isEmpty()) return source
        // markdown 标题不含答案，但它是紧随内容的语境：紧邻保留块之前的标题一起留下（最多两层）。
        for (index in keep.toList()) {
            var cursor = index - 1
            var added = 0
            while (cursor >= 0 && added < 2 && blocks[cursor].isHeadingBlock()) {
                keep += cursor
                cursor--
                added++
            }
        }
        val scores = scored.toMap()
        var total = keep.sumOf { blocks[it].length + 1 }
        while (total > allowance && keep.size > 1) {
            // 先丢分数最低的；同分丢位置靠后的（靠前的条目更像概述）
            val dropAt = keep.maxWith(compareBy({ scores[it] ?: 0 }, { it }))
            total -= blocks[dropAt].length + 1
            keep.remove(dropAt)
        }
        return keep.joinToString("\n") { blocks[it] }
    }

    private fun blocksOf(source: String): List<String> {
        val out = mutableListOf<String>()
        val current = StringBuilder()
        fun flush() {
            if (current.isNotEmpty()) {
                out += current.toString()
                current.setLength(0)
            }
        }
        for (line in source.lines()) {
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> flush()
                else -> {
                    // 列表项自成一个条目：用户手写/粘贴的记忆常常不留空行，
                    // 只认空行会把一整串事实当成一块，挑行等于没挑。
                    if (current.isNotEmpty() && trimmed.startsWithListItem()) flush()
                    if (current.isNotEmpty()) current.append('\n')
                    current.append(line.trimEnd())
                }
            }
        }
        flush()
        return out
    }

    private fun String.startsWithListItem(): Boolean {
        if (startsWith("- ") || startsWith("* ") || startsWith("+ ") || startsWith("• ")) return true
        var digits = 0
        while (digits < length && this[digits].isDigit()) digits++
        return digits in 1..3 && digits < length && (this[digits] == '.' || this[digits] == ')')
    }

    private fun String.isHeadingBlock(): Boolean =
        lines().all { line -> line.trimStart().startsWith("#") }

    private fun score(normalizedText: String): Int {
        var termHits = 0
        for (term in terms) if (normalizedText.containsRecallLexeme(term)) termHits++
        var expandedHits = 0
        for (term in expanded) if (normalizedText.containsRecallLexeme(term)) expandedHits++
        var charHits = 0
        for (ch in contentChars) if (normalizedText.indexOf(ch) >= 0) charHits++
        // 实词字只做加分且封顶 2：单个汉字重合不足以单独把一块文字选出来。
        return termHits * 3 + expandedHits * 2 + minOf(2, charHits)
    }

    companion object {
        /** 查询词面为空（偏好文件、宽泛兜底）时返回 null，调用方保持整段注入。 */
        fun of(query: String): RecallEntryFocus? {
            if (query.isBlank()) return null
            val recall = MemoryRecallEngine.analyze(query)
            if (recall.terms.isEmpty() && recall.expanded.isEmpty() && recall.contentChars.isEmpty()) return null
            return RecallEntryFocus(recall.terms, recall.expanded, recall.contentChars)
        }
    }
}

private fun sha256(text: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

internal fun UIMessagePart.Tool.recalledFiles(): List<RecallExcerpt> {
    if (toolName != MemoryToolNames.READ || !isExecuted) return emptyList()
    val result = runCatching {
        Json.parseToJsonElement(output.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text })
    }.getOrNull() as? JsonObject ?: return emptyList()
    return (result["files"] as? JsonArray).orEmpty().mapNotNull { entry ->
        val obj = entry as? JsonObject ?: return@mapNotNull null
        val path = (obj["path"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        val content = (obj["content"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        RecallExcerpt(path, content)
    }
}
