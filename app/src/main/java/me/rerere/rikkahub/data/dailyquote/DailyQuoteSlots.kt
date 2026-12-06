package me.rerere.rikkahub.data.dailyquote

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * 「每日一句」的时段规则：本地时间每天 00:00 与 12:00 各算一个新时段。
 *
 * 只做纯计算，方便单测覆盖跨日、跨月、时区与夏令时；调度和网络请求不在这里。
 */
object DailyQuoteSlots {
    private val DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    /** 当前时段的稳定键：日期 + AM/PM，换日或过中午都会变。 */
    fun slotKey(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
        val time = instant.atZone(zone)
        val half = if (time.hour < 12) "AM" else "PM"
        return "${time.format(DAY)}-$half"
    }

    /** 中文提示词里的时段描述，不参与键计算。 */
    fun periodLabel(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        if (instant.atZone(zone).hour < 12) "中午" else "深夜"

    /** 距离下一个时段边界（下一个 00:00 或 12:00）还有多少毫秒，至少 1 分钟。 */
    fun millisUntilNextSlot(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): Long {
        val now = instant.atZone(zone)
        val next = nextBoundary(now)
        return Duration.between(now, next).toMillis().coerceAtLeast(60_000L)
    }

    internal fun nextBoundary(now: ZonedDateTime): ZonedDateTime {
        val todayNoon = now.toLocalDate().atTime(12, 0).atZone(now.zone)
        val tomorrow = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
        return when {
            now < todayNoon -> todayNoon
            else -> tomorrow
        }
    }
}
