package me.rerere.rikkahub.data.model

import me.rerere.rikkahub.data.skills.SkillFrontmatterParser
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.uuid.Uuid

/**
 * 记忆库里的一个 Markdown 文件。
 *
 * [version] 由内容算出，写操作用它做乐观锁：内容没变版本就不变。
 */
data class MemoryFile(
    val path: String,
    val content: String,
    val updatedAt: Long,
    /** 0 表示正常；非 0 为移入“最近删除”的时间 */
    val deletedAt: Long = 0,
) {
    val isDeleted: Boolean get() = deletedAt != 0L

    val version: String by lazy { memoryVersionOf(content) }

    private val frontmatter by lazy { SkillFrontmatterParser.parse(content) }

    /** frontmatter 里的一句话描述，用于清单 */
    val description: String get() = frontmatter["description"]?.trim().orEmpty()

    val aliases: List<String> get() = frontmatter.getList("aliases")

    val isOutdated: Boolean get() = frontmatter.toMap()["outdated"]?.toString()?.equals("true", ignoreCase = true) == true

    fun contentWithOutdated(outdated: Boolean): String {
        val attributes = frontmatter.toMap().toMutableMap()
        if (outdated) attributes["outdated"] = "true" else attributes.remove("outdated")
        return SkillFrontmatterParser.compose(attributes, editableBody)
    }

    internal val importance: Int get() = frontmatter.toMap()["importance"]?.toString()?.toIntOrNull()?.coerceIn(0, 5) ?: 0

    /**
     * 用户最后一次点「确认仍然有效」的日期，写在 frontmatter 的 `confirmed` 里。
     *
     * YAML 会把 `confirmed: 2026-12-03` 解析成日期对象，所以这里不能只按字符串取。
     */
    val confirmedAt: LocalDate? get() = parseMemoryDate(frontmatter.toMap()["confirmed"])

    /** 最近一次确认：手动确认过取确认日期，否则算文件最后更新时间。 */
    val lastConfirmedDate: LocalDate
        get() {
            val updated = Instant.ofEpochMilli(updatedAt).atZone(ZoneId.systemDefault()).toLocalDate()
            val confirmed = confirmedAt
            return if (confirmed != null && confirmed.isAfter(updated)) confirmed else updated
        }

    /**
     * 是否需要重新确认：距最近一次确认已超过 [RECONFIRM_AFTER_DAYS] 天。
     *
     * 只做提示，不自动停止召回——记忆是否仍然成立只有用户或模型能判断；
     * 已标记过时（[isOutdated]）和已删除的文件不再提示，它们本来就不参与召回。
     */
    fun needsReconfirmation(
        today: LocalDate,
        maxAgeDays: Long = RECONFIRM_AFTER_DAYS,
    ): Boolean {
        if (isOutdated || isDeleted) return false
        return ChronoUnit.DAYS.between(lastConfirmedDate, today) >= maxAgeDays
    }

    /** 写入「今天确认过」；其他 frontmatter 键和正文原样保留。 */
    fun contentWithConfirmed(date: LocalDate): String {
        val attributes = frontmatter.toMap().toMutableMap()
        // frontmatter 解析失败时整段原文都是正文，加字段会把它改坏，直接放弃这次写入
        if (attributes.isEmpty() && content.trimStart().startsWith("---")) return content
        attributes["confirmed"] = date.toString()
        return SkillFrontmatterParser.compose(attributes, editableBody)
    }

    /** 去掉 frontmatter 后的正文 */
    val body: String get() = SkillFrontmatterParser.extractBody(content)

    /** 给用户看的正文：`[stated]` 是写给模型的标记，界面上不显示 */
    val displayBody: String get() = recallBody.replace(statedMarkerRegex, "$1")

    internal val recallBody: String get() = withoutSources(body)
    internal val recallContent: String get() = withoutSources(content)

    private fun withoutSources(text: String): String =
        if ("<!-- history-source " in text) {
            text.lineSequence().filterNot { it.startsWith("<!-- history-source ") }.joinToString("\n").trimEnd()
        } else text

    internal fun appendedHistoryFact(fact: String, source: String): String {
        val sources = editableBody.lineSequence().filter { it.startsWith("<!-- history-source ") }.toList()
        val updatedBody = buildString {
            appendLine(withoutSources(editableBody).trimEnd())
            appendLine()
            appendLine("- [stated] $fact")
            appendLine()
            sources.forEach { appendLine(it) }
            appendLine(source)
        }
        return if (frontmatter.toMap().isEmpty()) updatedBody else {
            SkillFrontmatterParser.compose(frontmatter.toMap(), updatedBody)
        }
    }

    /** Existing local anchors; one memory file may merge facts from several messages. */
    val historySources: List<MemoryHistorySource> get() = body.lineSequence()
        .filter { it.startsWith("<!-- history-source ") && it.endsWith(" -->") }
        .mapNotNull { line ->
            val fields = line.removePrefix("<!-- history-source ").removeSuffix(" -->").split(' ')
            if (fields.size !in 3..4 || fields.any { it.isBlank() }) return@mapNotNull null
            val conversation = runCatching { Uuid.parse(fields[0]) }.getOrNull() ?: return@mapNotNull null
            val message = runCatching { Uuid.parse(fields[1]) }.getOrNull() ?: return@mapNotNull null
            MemoryHistorySource(conversation, message, fields[2], fields.getOrNull(3))
        }
        .distinct()
        .toList()
        .asReversed()

    /**
     * 编辑页里的正文。frontmatter 读不出来时（比如某个值里有没加引号的冒号）整段原文都算正文：
     * 那一段在各个输入框里都看不到，不留在正文里的话一保存就被悄悄换掉了。
     */
    val editableBody: String get() = if (frontmatter.toMap().isEmpty()) content else body

    /** 所在目录，根目录下的文件是 "/" */
    val directory: String get() = path.substringBeforeLast('/').ifEmpty { "/" }

    /** 去掉目录和 .md 后缀的文件名 */
    val name: String get() = path.substringAfterLast('/').removeSuffix(".md")

    /** 界面上显示的标题：frontmatter 里的 title，没写时从文件名推出来（frontend-tooling 显示成 Frontend Tooling） */
    val title: String get() = frontmatter["title"]?.trim()?.ifEmpty { null } ?: memoryTitleOf(name)

    /**
     * 用编辑页分开填的各项拼出新的文件内容。
     *
     * name 跟着路径走，不由用户填；留空的项不写；frontmatter 里其他的键原样保留。
     */
    fun contentWith(title: String, description: String, aliases: List<String>, body: String): String {
        val values = linkedMapOf<String, Any?>("name" to name)
        title.toSingleLine().takeIf { it.isNotEmpty() }?.let { values["title"] = it }
        description.toSingleLine().takeIf { it.isNotEmpty() }?.let { values["description"] = it }
        aliases.takeIf { it.isNotEmpty() }?.let { values["aliases"] = it }
        frontmatter.toMap().forEach { (key, value) -> if (key !in editableKeys) values[key] = value }
        return SkillFrontmatterParser.compose(values, body)
    }

    companion object {
        const val PROFILE_PATH = "/profile.md"
        const val PREFERENCES_PATH = "/preferences.md"
        const val MAX_BYTES = 48 * 1024

        /** 超过这个天数没确认，「记忆管理」里提示重新确认。只提示，不影响召回。 */
        const val RECONFIRM_AFTER_DAYS = 180L

        /** 规范化模型或用户给出的路径，不合法时返回 null */
        fun normalizePath(raw: String): String? = MemoryPaths.normalize(raw)
    }
}

data class MemoryHistorySource(
    val conversationId: Uuid,
    val messageId: Uuid,
    val time: String,
    val jobId: String?,
)

// 编辑页有对应输入框的键，加上跟着路径走的 name
private val editableKeys = setOf("name", "title", "description", "aliases")

// 清单里一个文件占一行，标题和描述里不能有换行
private fun String.toSingleLine(): String = replace(Regex("\\s+"), " ").trim()

// 列表项开头的 [stated] 标记，保留前面的列表符号
private val statedMarkerRegex = Regex("""(?m)^(\s*[-*+]\s+)\[stated\]\s*""", RegexOption.IGNORE_CASE)

// 记忆管理中个人资料和偏好排在最前
private val pinnedPathOrder = listOf(MemoryFile.PROFILE_PATH, MemoryFile.PREFERENCES_PATH)
private val directoryOrder = listOf("/", "/topics", "/areas", "/people")

private fun <T> List<T>.orderOf(item: T) = indexOf(item).let { if (it < 0) size else it }

/** 把路径里用连字符或下划线拼的名字转成界面上的标题 */
fun memoryTitleOf(name: String): String =
    name.split('-', '_', ' ')
        .filter { it.isNotEmpty() }
        .joinToString(" ") { word -> word.replaceFirstChar { it.titlecase() } }

/** 按目录分组，用于在界面上展示 */
fun List<MemoryFile>.groupByDirectory(): List<Pair<String, List<MemoryFile>>> =
    sortedWith(compareBy({ pinnedPathOrder.orderOf(it.path) }, { it.path }))
        .groupBy { it.directory }
        .toList()
        .sortedWith(compareBy({ directoryOrder.orderOf(it.first) }, { it.first }))

private fun parseMemoryDate(value: Any?): LocalDate? = when (value) {
    null -> null
    is LocalDate -> value
    // SnakeYAML 的 SafeConstructor 把 ISO 日期解析成 java.util.Date（UTC 零点）
    is java.util.Date -> value.toInstant().atZone(ZoneOffset.UTC).toLocalDate()
    else -> runCatching { LocalDate.parse(value.toString().trim()) }.getOrNull()
}

private fun memoryVersionOf(content: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(content.toByteArray())
        .joinToString("") { "%02x".format(it) }
        .take(12)
