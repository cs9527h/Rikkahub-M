package me.rerere.rikkahub.ui.components.message

private val ListMarkerRegex = Regex("^ {0,3}([-*+]|\\d{1,9}[.)])\\s")
private val FenceRegex = Regex("^ {0,3}(`{3,}|~{3,})")

private data class ParagraphRange(
    val start: Int,
    var end: Int,
    var containsListMarker: Boolean = false,
)

/**
 * 把 Markdown 按空行拆成段落，用于把一条助手回复拆成多个气泡显示。
 *
 * 代码块、`$$`/`\[` 公式块里的空行不拆；空行后缩进的内容是上一个列表项的延续，并回上一段。
 * 每段用原文的范围表示，保留段内换行、空行和空格，供长按引用。
 */
fun splitMarkdownParagraphs(text: String): List<String> {
    val chunks = mutableListOf<ParagraphRange>()
    var current: ParagraphRange? = null
    var offset = 0
    // 当前所在代码块的围栏，比如 ``` 或 ~~~~
    var fence: String? = null
    var mathEnd: String? = null

    for (line in text.lineSequence()) {
        val start = offset
        val end = start + line.length
        offset = when (text.getOrNull(end)) {
            '\r' -> if (text.getOrNull(end + 1) == '\n') end + 2 else end + 1
            '\n' -> end + 1
            else -> end
        }

        val trimmed = line.trim()
        when {
            fence != null -> {
                if (trimmed.startsWith(fence) && trimmed.all { it == fence[0] }) fence = null
            }

            mathEnd != null -> {
                if (trimmed == mathEnd) mathEnd = null
            }

            trimmed.isEmpty() -> {
                current = null
                continue
            }

            else -> {
                FenceRegex.find(line)?.let { fence = it.groupValues[1] }
                when (trimmed) {
                    "$$" -> mathEnd = "$$"
                    "\\[" -> mathEnd = "\\]"
                }
            }
        }

        val chunk = current ?: run {
            val previous = chunks.lastOrNull()
            if (previous != null && previous.containsListMarker && (line.startsWith(" ") || line.startsWith("\t"))) {
                previous
            } else {
                ParagraphRange(start, end).also(chunks::add)
            }
        }
        chunk.end = end
        chunk.containsListMarker = chunk.containsListMarker || ListMarkerRegex.containsMatchIn(line)
        current = chunk
    }
    return chunks.map { text.substring(it.start, it.end) }
}
