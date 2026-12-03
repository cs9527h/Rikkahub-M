package me.rerere.rikkahub.ui.hooks

private val SourceLineBreak = Regex("\r\n|[\r\n]")

/** Add Markdown quote markers without normalizing or truncating the selected source. */
internal fun formatChatQuote(text: String): String = "> " + SourceLineBreak.replace(text) { "${it.value}> " }
