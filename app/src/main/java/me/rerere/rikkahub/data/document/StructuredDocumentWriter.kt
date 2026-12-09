package me.rerere.rikkahub.data.document

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/**
 * 原生结构化文本生成：CSV / Markdown 表格 / JSON。
 *
 * 这不是把字符串拼一拼：CSV 按 RFC 4180 处理逗号、引号与换行；Markdown 表格转义
 * 竖线和换行；JSON 先解析再按稳定缩进输出，避免生成不可解析的文件。
 */
object StructuredDocumentWriter {
    fun csv(headers: List<String>, rows: List<List<String>>): String {
        val all = buildList {
            if (headers.isNotEmpty()) add(headers)
            addAll(rows)
        }
        return all.joinToString("\n") { row -> row.joinToString(",") { escapeCsv(it) } }
    }

    fun markdownTable(title: String, headers: List<String>, rows: List<List<String>>): String {
        require(headers.isNotEmpty()) { "Markdown 表格至少需要一列表头" }
        val builder = StringBuilder()
        if (title.isNotBlank()) builder.append("# ").append(title.trim()).append("\n\n")
        builder.append("| ").append(headers.joinToString(" | ") { escapeMarkdownCell(it) }).append(" |\n")
        builder.append("| ").append(headers.joinToString(" | ") { "---" }).append(" |\n")
        rows.forEach { row ->
            builder.append("| ")
            builder.append(
                (0 until headers.size).joinToString(" | ") { index ->
                    escapeMarkdownCell(row.getOrElse(index) { "" })
                },
            )
            builder.append(" |\n")
        }
        return builder.toString().trimEnd()
    }

    fun prettyJson(raw: String): String {
        require(raw.isNotBlank()) { "JSON 内容不能为空" }
        val element: JsonElement = Json.parseToJsonElement(raw)
        return Json { prettyPrint = true }.encodeToString(JsonElement.serializer(), element)
    }

    private fun escapeCsv(value: String): String {
        val needsQuote = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuote) "\"${value.replace("\"", "\"\"")}\"" else value
    }

    private fun escapeMarkdownCell(value: String): String =
        value.replace("\\", "\\\\").replace("|", "\\|").replace("\r\n", "<br>").replace("\n", "<br>")
}
