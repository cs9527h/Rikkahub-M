package me.rerere.ai.util

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * 解析 HTTP `Retry-After` 响应头。
 *
 * 服务端限流（429）和部分 503 会带回这个头，告诉客户端"多久之后再试"。它有两种写法：
 *
 * - 秒数：`Retry-After: 120`（也可能是小数，个别网关会这么写）；
 * - HTTP 日期：`Retry-After: Wed, 21 Oct 2015 07:28:00 GMT`。
 *
 * 两种都认，其它写法（空值、负数、乱码、已经过去的日期）一律返回 null，
 * 让调用方回落到自己的指数退避，而不是因为一个坏头把等待时间算成 0 或负数。
 */
object RetryAfter {
    /** 单个头最多接受 1 小时：再长也没有用户会等，交给调用方按自己的上限截断。 */
    private val MAX_HINT = 3600.seconds

    fun parse(raw: String?, nowMillis: Long = System.currentTimeMillis()): Duration? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null

        // 纯数字（含小数）走快路径，不必碰日期解析
        text.toDoubleOrNull()?.let { seconds ->
            if (!seconds.isFinite() || seconds <= 0.0) return null
            return (seconds * 1000.0).milliseconds.coerceAtMost(MAX_HINT)
        }

        val target = parseHttpDate(text) ?: return null
        val delta = target - nowMillis
        if (delta <= 0L) return null
        return delta.milliseconds.coerceAtMost(MAX_HINT)
    }

    /**
     * 只认 RFC 1123 这一种（HTTP 规范唯一允许的日期格式）。
     * 不用 `java.time` 的 RFC_1123 解析器是因为它对单数字日期、GMT/UTC 的容忍度不稳定，
     * 这里手写一份，坏输入直接返回 null。
     */
    private fun parseHttpDate(text: String): Long? = try {
        val formats = listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, d MMM yyyy HH:mm:ss zzz",
            "EEEE, dd-MMM-yy HH:mm:ss zzz",
        )
        val locale = java.util.Locale.US
        formats.firstNotNullOfOrNull { pattern ->
            runCatching {
                java.text.SimpleDateFormat(pattern, locale).apply {
                    isLenient = false
                    timeZone = java.util.TimeZone.getTimeZone("GMT")
                }.parse(text)?.time
            }.getOrNull()
        }
    } catch (error: Exception) {
        null
    }
}
