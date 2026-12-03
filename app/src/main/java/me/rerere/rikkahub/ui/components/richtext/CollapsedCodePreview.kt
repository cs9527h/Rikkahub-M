package me.rerere.rikkahub.ui.components.richtext

/** 折叠阈值：超过这个行数的代码块默认折叠（用户可在设置里关掉自动折叠） */
internal const val CODE_BLOCK_COLLAPSE_LINES = 10

/**
 * 代码块的折叠状态机。
 *
 * - [totalLines] 按换行符切出来的行数，和渲染时的行数一致（末行没有换行也算一行）。
 * - [previewEnd] 折叠时的结束位置（end-exclusive，保留原始换行符）；不需要折叠时为 null。
 * - [hiddenLines] 折叠后看不到的行数，用于「展开」按钮上的计数。
 */
internal data class CodeBlockFoldState(
    val totalLines: Int,
    val collapseLines: Int,
    val hiddenLines: Int,
    val previewEnd: Int?,
) {
    val isFoldable: Boolean get() = previewEnd != null
}

/** 数一段文本有多少行：换行符个数 + 1（空串也算一行） */
internal fun codeBlockLineCount(text: String): Int {
    if (text.isEmpty()) return 1
    var lines = 1
    var index = 0
    while (index < text.length) {
        val char = text[index]
        if (char == '\n' || char == '\r') {
            lines++
            if (char == '\r' && index + 1 < text.length && text[index + 1] == '\n') index++
        }
        index++
    }
    return lines
}

/**
 * 计算折叠状态：超过 [collapseLines] 行时折到前 [collapseLines] 行。
 *
 * 只有真的还有内容被藏起来才认为可折叠 —— 末尾多出来的换行不算「更多代码」，
 * 否则会出现点了「展开」什么也没变的按钮。
 */
internal fun codeBlockFoldState(
    code: String,
    collapseLines: Int = CODE_BLOCK_COLLAPSE_LINES,
): CodeBlockFoldState {
    require(collapseLines > 0) { "collapseLines must be positive: $collapseLines" }
    val totalLines = codeBlockLineCount(code)
    if (totalLines <= collapseLines) return CodeBlockFoldState(totalLines, collapseLines, 0, previewEnd = null)

    var index = 0
    var breaks = 0
    var previewEnd: Int? = null
    while (index < code.length) {
        val char = code[index]
        if (char == '\r' || char == '\n') {
            val newlineStart = index
            if (char == '\r' && code.getOrNull(index + 1) == '\n') index++
            breaks++
            if (breaks == collapseLines) {
                previewEnd = newlineStart
                break
            }
        }
        index++
    }
    if (previewEnd == null) return CodeBlockFoldState(totalLines, collapseLines, 0, previewEnd = null)

    // 只有换行符的尾巴没有内容可展开，不出折叠按钮
    if (code.substring(previewEnd).isBlank()) {
        return CodeBlockFoldState(totalLines, collapseLines, 0, previewEnd = null)
    }
    val hiddenLines = (totalLines - collapseLines).coerceAtLeast(1)
    return CodeBlockFoldState(totalLines, collapseLines, hiddenLines, previewEnd)
}

/**
 * 折叠时保留的结束位置（end-exclusive），不可折叠时为 null。
 * 保留原始换行符，切出来的预览和原文逐字一致。
 */
internal fun collapsedCodePreviewEnd(code: String): Int? = codeBlockFoldState(code).previewEnd
