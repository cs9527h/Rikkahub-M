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
/**
 * 不参与打分的疑问词与虚词。
 *
 * 英文虚词以前只挡了十来个，于是「Where do the spare lanyards go?」里的 where / do / go
 * 都被当成实词：库里的记忆当然「没提到」它们，加权覆盖被这三个词拉低，正常的短问会掉出门槛。
 * 中文常见疑问词同理——它们只说明用户在问，不说明问什么。
 */
private val stopWords = setOf(
    "the", "and", "for", "what", "how", "can", "you", "that", "with", "about", "this",
    "a", "an", "is", "are", "was", "were", "be", "been", "do", "does", "did", "to", "of", "in", "on", "at",
    "it", "its", "we", "our", "i", "my", "me", "he", "she", "they", "them", "there", "where", "when", "which",
    "who", "whom", "whose", "why", "should", "would", "could", "will", "shall", "may", "might", "must",
    "have", "has", "had", "not", "no", "up", "out", "into", "if", "or", "but", "so", "as", "by", "from",
    "than", "too", "very", "just", "also", "go", "goes", "get", "gets",
    "我的", "你的", "什么", "怎么", "一下", "这个", "那个", "我想", "帮我", "知道", "是否", "之前", "现在",
)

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

internal fun recallExcerpts(files: List<MemoryFile>, maxChars: Int = 4_000): List<RecallExcerpt> {
    var remaining = maxChars
    val seen = HashSet<String>()
    return files.mapNotNull { file ->
        if (remaining < 60) return@mapNotNull null
        val source = file.recallBody.trim()
        if (source.isBlank()) return@mapNotNull null
        val allowance = minOf(1_250, remaining - file.path.length - 20)
        if (allowance <= 0) return@mapNotNull null
        val text = source.take(allowance).trimEnd().trimEnd { it.isHighSurrogate() }
        if (text.isBlank()) return@mapNotNull null
        // 相同正文在多个主题/历史文件里重复时只给模型一份，避免 Token 和前缀抖动。
        if (!seen.add(sha256(text))) return@mapNotNull null
        remaining -= text.length + file.path.length + 20
        RecallExcerpt(file.path, text)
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
