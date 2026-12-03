package me.rerere.rikkahub.ui.components.message

/** Read exactly the highlighted UTF-16 range; never fall back to quoting the whole message. */
internal fun selectedMessageQuote(source: CharSequence, start: Int, end: Int): String? {
    val from = minOf(start, end)
    val until = maxOf(start, end)
    if (from < 0 || until > source.length || from == until) return null
    // An accessibility caller can supply invalid offsets even when native selection handles do not.
    fun splitsSurrogate(index: Int): Boolean =
        index > 0 && index < source.length && source[index - 1].isHighSurrogate() && source[index].isLowSurrogate()
    if (splitsSurrogate(from) || splitsSurrogate(until)) return null
    return source.subSequence(from, until).toString().takeUnless { it.isBlank() }
}
