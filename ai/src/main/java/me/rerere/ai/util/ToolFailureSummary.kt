package me.rerere.ai.util

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 工具失败结果的结构化视图，供 UI 直接展示「发生了什么 / 下一步做什么」。
 *
 * [toolFailureMessage] 生成的是给模型看的纯文本；聊天页如果只把这段原文摊开，用户看到的是一行
 * 夹着 type= 的英文。这里只解析我们自己生成的固定格式，不猜别的文本，解析失败就返回 null，
 * UI 继续走原来的原文展示。
 */
data class ToolFailureSummary(
    val toolName: String,
    val reason: String,
    val action: String,
    val type: String,
)

private val TYPE_SUFFIX = Regex(""" \[type=([A-Za-z0-9_.${'$'}]+)]$""")
private val PREFIX = Regex("""^Tool "([A-Za-z0-9_.:-]{1,64})" failed: """)

/**
 * 解析 [toolFailureMessage] 的输出。只接受完整匹配，截断、被模型改写或用户自己输入的同形文本都返回 null。
 */
fun parseToolFailureSummary(text: String): ToolFailureSummary? {
    val body = text.trim()
    val suffix = TYPE_SUFFIX.find(body) ?: return null
    val type = suffix.groupValues[1]
    val head = PREFIX.find(body) ?: return null
    val tail = body.substring(head.range.last + 1, suffix.range.first)
    val separator = tail.indexOf(". ")
    if (separator <= 0 || separator >= tail.lastIndex) return null
    return ToolFailureSummary(
        toolName = head.groupValues[1],
        reason = tail.substring(0, separator),
        action = tail.substring(separator + 2),
        type = type,
    )
}

/**
 * 从工具步骤的整段输出里解析失败摘要，兼容两种形态：
 *
 * 1. 纯文本（旧输出、被截断的预览、MCP 不可用文案）；
 * 2. `AgentLoop.errorOutput` 把分类文案包成的 `{"error": "..."}`——它是合法 JSON，
 *    不能靠「输出不是 JSON」来判定失败，否则原因 + 下一步卡片永远不会出现。
 *
 * 解析不到（普通工具结果、别的 `error` 码、被模型改写过的文本）返回 null，UI 走原有渲染。
 */
fun parseToolFailureSummaryFromOutput(text: String): ToolFailureSummary? {
    val trimmed = text.trim()
    parseToolFailureSummary(trimmed)?.let { return it }
    val root = runCatching { json.parseToJsonElement(trimmed) }.getOrNull() as? JsonObject ?: return null
    val errorText = root["error"]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
        ?: return null
    return parseToolFailureSummary(errorText)
}
