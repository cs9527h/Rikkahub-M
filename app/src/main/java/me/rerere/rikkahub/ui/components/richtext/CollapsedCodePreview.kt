package me.rerere.rikkahub.ui.components.richtext

private const val COLLAPSE_LINES = 10

/**
 * End-exclusive offset of the first ten lines, or null if all lines fit.
 * Keep the original line separators and stop at the first hidden line.
 */
internal fun collapsedCodePreviewEnd(code: String): Int? {
    var index = 0
    var breaks = 0
    while (index < code.length) {
        val char = code[index]
        if (char == '\r' || char == '\n') {
            if (++breaks == COLLAPSE_LINES) return index
            if (char == '\r' && code.getOrNull(index + 1) == '\n') index++
        }
        index++
    }
    return null
}
