package me.rerere.ai.provider.diagnostics

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.MessageDigest

/**
 * 比较**最终序列化后的 HTTP 请求体**，回答两个问题：
 *
 * 1. 两次请求从第几条消息开始不一样（不是「内部对象看起来一样」）；
 * 2. 差异点之前，消息数组里有多少字符是逐字节相同的（也就是下一轮还能复用的部分）。
 *
 * 报告里只有下标、角色、长度和哈希，不含正文、工具参数、URL 或密钥。正文只在本对象内部
 * 参与比较，不进入 [PrefixReport]。
 *
 * 为什么按消息元素比较而不是只比整份字节：Provider 的请求体字段顺序是 `model, messages,
 * ..., tools`，`tools` 排在 `messages` 之后。消息数组中段一旦出现差异，整份字节的公共前缀
 * 就停在那里，看不出「系统提示 + 工具定义」其实仍然稳定。元素级比较 + 数组内字符前缀，
 * 才是供应商缓存真正认的那段前缀。
 */
object RequestPrefixDiff {

    /** 一次请求的可比较形态：原始序列化字节 + 消息数组的位置 */
    class SerializedRequest(
        val body: String,
        val messageKey: String,
    ) {
        val root: JsonObject = runCatching { Json.parseToJsonElement(body).jsonObject }
            .getOrElse { error("请求体不是 JSON 对象，无法定位消息数组") }
        val messages: JsonArray = runCatching { root[messageKey]?.jsonArray }
            .getOrNull() ?: JsonArray(emptyList())

        /** 消息数组在请求体里的 `[` 与 `]` 下标 */
        val arraySpan: IntRange? = locateArray(body, messageKey)

        /** 每条消息元素在请求体里的起始下标 */
        val elementStarts: List<Int> = arraySpan?.let { span -> elementStarts(body, span.first) }.orEmpty()
    }

    data class PrefixReport(
        val messageKey: String,
        val previousLength: Int,
        val currentLength: Int,
        /** 整份请求体的逐字符公共前缀长度 */
        val commonPrefixChars: Int,
        /** 整份请求体的公共前缀占比（按上一份长度算） */
        val reusedBodyRatio: Double,
        val previousElements: Int,
        val currentElements: Int,
        /** 第一个不一样的消息下标；两份完全相同为 null */
        val firstDivergentElement: Int?,
        val previousDivergentRole: String?,
        val currentDivergentRole: String?,
        /** 差异元素在上一份 / 当前请求体里的起始下标 */
        val previousElementStart: Int?,
        val currentElementStart: Int?,
        /** 上一份请求里，消息数组内可复用的字符数（差异点之前） */
        val reusedMessageChars: Int,
        /** 上一份请求的消息数组总字符数 */
        val previousMessageChars: Int,
        /** 缓存真正能复用的比例：只按消息数组算，不含排在后面的 tools 等字段 */
        val reusedMessageRatio: Double,
        val commonPrefixHash: String,
        val previousBodyHash: String,
        val currentBodyHash: String,
        /** 当前请求每条元素的结构摘要：下标:角色:字符数，不含正文 */
        val structure: List<String>,
    ) {
        /** 差异点之前是否逐字节相同 */
        val divergenceInsidePrefix: Boolean
            get() {
                val start = currentElementStart ?: return true
                return commonPrefixChars >= start
            }

        fun describe(): String = buildString {
            append("key=$messageKey ")
            append("elements=$previousElements->$currentElements ")
            append("firstDivergent=$firstDivergentElement($previousDivergentRole->$currentDivergentRole) ")
            append("reusedMessages=$reusedMessageChars/$previousMessageChars ")
            append("reused=${"%.1f".format(reusedMessageRatio * 100)}% ")
            append("commonBodyChars=$commonPrefixChars ")
            append("hash=$commonPrefixHash ")
            append("previous=$previousBodyHash current=$currentBodyHash")
        }
    }

    fun compare(
        previous: SerializedRequest,
        current: SerializedRequest,
    ): PrefixReport {
        require(previous.messageKey == current.messageKey) {
            "两条请求的消息数组不在同一个字段，无法比较前缀"
        }
        val previousCanonical = previous.messages.map { it.toString() }
        val currentCanonical = current.messages.map { it.toString() }

        val shared = minOf(previousCanonical.size, currentCanonical.size)
        var first = 0
        while (first < shared && previousCanonical[first] == currentCanonical[first]) first++
        val divergent = when {
            first < shared -> first
            previousCanonical.size != currentCanonical.size -> first
            else -> null
        }

        val common = commonPrefixLength(previous.body, current.body)
        val previousStart = divergent?.let { previous.elementStarts.getOrNull(it) }
        val currentStart = divergent?.let { current.elementStarts.getOrNull(it) }

        // 差异点之前、上一份请求消息数组里可复用的字符数
        val reusable = when {
            previous.arraySpan == null -> 0
            divergent == null -> previous.arraySpan.last - previous.arraySpan.first + 1
            previousStart != null -> (previousStart - previous.arraySpan.first).coerceAtLeast(0)
            // 差异点落在「上一份已经不存在的元素」之后：整段数组都能复用
            else -> previous.arraySpan.last - previous.arraySpan.first + 1
        }
        val previousMessageChars = previous.arraySpan?.let { it.last - it.first + 1 } ?: 0

        return PrefixReport(
            messageKey = previous.messageKey,
            previousLength = previous.body.length,
            currentLength = current.body.length,
            commonPrefixChars = common,
            reusedBodyRatio = if (previous.body.isEmpty()) 0.0 else common.toDouble() / previous.body.length,
            previousElements = previousCanonical.size,
            currentElements = currentCanonical.size,
            firstDivergentElement = divergent,
            previousDivergentRole = divergent?.let { previousCanonical.getOrNull(it) }?.let(::roleOf),
            currentDivergentRole = divergent?.let { currentCanonical.getOrNull(it) }?.let(::roleOf),
            previousElementStart = previousStart,
            currentElementStart = currentStart,
            reusedMessageChars = reusable,
            previousMessageChars = previousMessageChars,
            reusedMessageRatio = if (previousMessageChars == 0) 0.0 else reusable.toDouble() / previousMessageChars,
            commonPrefixHash = shortHash(previous.body.take(common)),
            previousBodyHash = shortHash(previous.body),
            currentBodyHash = shortHash(current.body),
            structure = current.messages.mapIndexed { index, element ->
                "$index:${roleOf(element.toString())}:${element.toString().length}"
            },
        )
    }

    fun compare(previousBody: String, currentBody: String, messageKey: String): PrefixReport =
        compare(SerializedRequest(previousBody, messageKey), SerializedRequest(currentBody, messageKey))

    /**
     * 找到 `"key":[` 里这一对中括号的下标区间。
     *
     * 不用正则：正文里可能就有 `"messages": [` 这样的字样，必须按 JSON 结构走。
     */
    private fun locateArray(body: String, key: String): IntRange? {
        val marker = "\"$key\""
        var searchFrom = 0
        while (true) {
            val keyAt = body.indexOf(marker, searchFrom)
            if (keyAt < 0) return null
            searchFrom = keyAt + marker.length
            var cursor = keyAt + marker.length
            while (cursor < body.length && body[cursor].isWhitespace()) cursor++
            if (cursor >= body.length || body[cursor] != ':') continue
            cursor++
            while (cursor < body.length && body[cursor].isWhitespace()) cursor++
            if (cursor >= body.length || body[cursor] != '[') continue
            val end = skipValue(body, cursor)
            if (end > cursor) return cursor until end
        }
    }

    /** 从数组的 `[` 开始，逐个记录每个元素的起始下标 */
    private fun elementStarts(body: String, arrayOpen: Int): List<Int> {
        val starts = mutableListOf<Int>()
        var cursor = arrayOpen + 1
        while (cursor < body.length) {
            while (cursor < body.length && (body[cursor].isWhitespace() || body[cursor] == ',')) cursor++
            if (cursor >= body.length || body[cursor] == ']') break
            starts.add(cursor)
            val end = skipValue(body, cursor)
            if (end <= cursor) break
            cursor = end
        }
        return starts
    }

    /** 返回一个 JSON 值结束后的下标（不含） */
    private fun skipValue(body: String, start: Int): Int {
        var cursor = start
        when (body[cursor]) {
            '"' -> return skipString(body, cursor)
            '{', '[' -> {
                var depth = 0
                while (cursor < body.length) {
                    when (body[cursor]) {
                        '"' -> {
                            cursor = skipString(body, cursor)
                            continue
                        }
                        '{', '[' -> depth++
                        '}', ']' -> {
                            depth--
                            if (depth == 0) return cursor + 1
                        }
                    }
                    cursor++
                }
                return cursor
            }
            else -> {
                while (cursor < body.length && body[cursor] !in ",]}") cursor++
                return cursor
            }
        }
    }

    private fun skipString(body: String, start: Int): Int {
        var cursor = start + 1
        while (cursor < body.length) {
            when (body[cursor]) {
                '\\' -> cursor += 2
                '"' -> return cursor + 1
                else -> cursor++
            }
        }
        return cursor
    }

    private fun commonPrefixLength(a: String, b: String): Int {
        val limit = minOf(a.length, b.length)
        var index = 0
        while (index < limit && a[index] == b[index]) index++
        return index
    }

    private fun roleOf(canonicalElement: String): String =
        runCatching { Json.parseToJsonElement(canonicalElement).jsonObject }.getOrNull()?.let { obj ->
            obj["role"]?.jsonPrimitive?.contentOrNull
                ?: obj["type"]?.jsonPrimitive?.contentOrNull
                ?: "none"
        } ?: "raw"

    private fun roleOf(element: JsonElement): String = roleOf(element.toString())

    private fun shortHash(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
            .take(16)
}
