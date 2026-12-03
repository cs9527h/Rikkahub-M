package me.rerere.rikkahub.data.ai.diagnostics

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart

/**
 * 把最终发给 Provider 的消息列表序列化成与 OpenAI 兼容请求同形的 JSON 数组。
 *
 * 用途是前缀稳定性回归：断言「同一会话多轮请求，system / 历史前缀字节级一致」。
 * 这里比较的是**序列化后的请求体**，不是中间消息 DTO。文本消息序列化成
 * `{"role": "...", "content": "..."}`，字段顺序与转义口径与 OpenAI 兼容 Provider 一致；
 * 图片、工具调用等复杂片段在该回归里不构造。真实线上请求体仍由 Provider 组装，
 * 真实缓存命中（依赖供应商侧前缀缓存）需要真实 API Key 验证，属于外部阻塞项。
 */
internal object CanonicalRequestBody {
    private val json = Json { encodeDefaults = true }

    fun messagesArray(messages: List<UIMessage>): JsonArray = buildJsonArray {
        messages.forEach { message ->
            add(buildJsonObject {
                put("role", JsonPrimitive(message.role.name.lowercase()))
                val text = message.parts.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
                put("content", JsonPrimitive(text))
            })
        }
    }

    /** 最终请求体里 `messages` 字段的 JSON 字符串。 */
    fun bodyJson(messages: List<UIMessage>): String =
        json.encodeToString(JsonElement.serializer(), messagesArray(messages))

    /** 最终请求体字节（UTF-8），用于字节级前缀比对。 */
    fun bodyBytes(messages: List<UIMessage>): ByteArray = bodyJson(messages).toByteArray(Charsets.UTF_8)
}
