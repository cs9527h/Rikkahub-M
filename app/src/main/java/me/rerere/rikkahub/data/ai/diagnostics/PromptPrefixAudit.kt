package me.rerere.rikkahub.data.ai.diagnostics

import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import java.security.MessageDigest
import kotlin.uuid.Uuid

/**
 * 请求前缀差异检测。
 *
 * 只保留角色、片段数、字符数和 SHA-256；不记录消息正文、工具参数、URL 或 API Key。
 * 用来回答一个很具体的问题：两次请求从第几条消息开始不一样，前面的历史到底有没有保持稳定。
 */
internal data class PromptMessageFingerprint(
    val index: Int,
    val role: String,
    val partCount: Int,
    val chars: Int,
    val hash: String,
)

internal data class PromptPrefixReport(
    val previousMessages: Int,
    val currentMessages: Int,
    /** 从 0 开始的第一条不同消息；完全相同为 null */
    val firstDivergence: Int?,
    val commonPrefix: Int,
    val previousHash: String,
    val currentHash: String,
    /** 只看结构的摘要，不含正文 */
    val structure: List<String>,
) {
}

internal object PromptPrefixAudit {
    private const val MAX_TRACKED_CONVERSATIONS = 8

    // 只保留最近 8 个会话的哈希，避免调试工具自己变成常驻内存泄漏。
    private val last = object : LinkedHashMap<Uuid, List<PromptMessageFingerprint>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Uuid, List<PromptMessageFingerprint>>?) =
            size > MAX_TRACKED_CONVERSATIONS
    }

    /** 记录一次请求并和同一会话上一次请求比较；首次调用返回 null。 */
    fun observe(conversationId: Uuid, messages: List<UIMessage>): PromptPrefixReport? {
        val current = fingerprint(messages)
        val previous = synchronized(last) { last.put(conversationId, current) } ?: return null
        return compare(previous, current)
    }

    fun clear(conversationId: Uuid) {
        synchronized(last) { last.remove(conversationId) }
    }

    fun clearAll() {
        synchronized(last) { last.clear() }
    }

    fun fingerprint(messages: List<UIMessage>): List<PromptMessageFingerprint> =
        messages.mapIndexed { index, message ->
            val canonical = buildString {
                append(message.role.name)
                message.parts.forEach { part ->
                    append('\u0000')
                    append(canonicalPart(part))
                }
            }
            PromptMessageFingerprint(
                index = index,
                role = message.role.name,
                partCount = message.parts.size,
                chars = message.parts.sumOf { part -> visibleChars(part) },
                hash = sha256(canonical),
            )
        }

    fun compare(
        previous: List<PromptMessageFingerprint>,
        current: List<PromptMessageFingerprint>,
    ): PromptPrefixReport {
        val common = minOf(previous.size, current.size)
        var index = 0
        while (index < common && previous[index].hash == current[index].hash) index++
        val divergence = when {
            index < common -> index
            previous.size != current.size -> index
            else -> null
        }
        return PromptPrefixReport(
            previousMessages = previous.size,
            currentMessages = current.size,
            firstDivergence = divergence,
            commonPrefix = index,
            previousHash = sha256(previous.joinToString("\u0000") { it.hash }),
            currentHash = sha256(current.joinToString("\u0000") { it.hash }),
            structure = current.map { "${it.index}:${it.role}:${it.partCount}:${it.chars}" },
        )
    }

    private fun canonicalPart(part: UIMessagePart): String = when (part) {
        is UIMessagePart.Text -> "text\u0001" + part.text
        is UIMessagePart.Image -> "image\u0001" + part.url
        is UIMessagePart.Video -> "video\u0001" + part.url
        is UIMessagePart.Audio -> "audio\u0001" + part.url
        is UIMessagePart.Document -> "document\u0001" + part.url + "\u0001" + part.fileName + "\u0001" + part.mime
        is UIMessagePart.Reasoning -> "reasoning\u0001" + part.reasoning
        is UIMessagePart.ToolCall -> "tool_call\u0001" + part.toolName + "\u0001" + part.arguments
        is UIMessagePart.ToolResult -> "tool_result\u0001" + part.toolName + "\u0001" + part.content + "\u0001" + part.arguments
        is UIMessagePart.ServerTool -> "server_tool\u0001" + part.toolName + "\u0001" + part.input + "\u0001" + part.output
        is UIMessagePart.Tool -> buildString {
            append("tool\u0001").append(part.toolName).append('\u0001').append(part.input)
            part.output.forEach { append('\u0001').append(canonicalPart(it)) }
        }
        is UIMessagePart.Notice -> "notice\u0001" + part.text
        UIMessagePart.Search -> "search"
    }

    private fun visibleChars(part: UIMessagePart): Int = when (part) {
        is UIMessagePart.Text -> part.text.length
        is UIMessagePart.Reasoning -> part.reasoning.length
        is UIMessagePart.Tool -> part.input.length + part.output.sumOf(::visibleChars)
        is UIMessagePart.ToolCall -> part.arguments.length
        is UIMessagePart.ToolResult -> part.content.toString().length
        is UIMessagePart.ServerTool -> (part.input?.toString()?.length ?: 0) + (part.output?.toString()?.length ?: 0)
        is UIMessagePart.Notice -> part.text.length
        is UIMessagePart.Image -> part.url.length
        is UIMessagePart.Video -> part.url.length
        is UIMessagePart.Audio -> part.url.length
        is UIMessagePart.Document -> part.url.length
        UIMessagePart.Search -> 0
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
}
