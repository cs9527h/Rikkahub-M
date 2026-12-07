package me.rerere.rikkahub.utils

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.ChronoField
import java.util.Locale

fun Instant.toLocalDate(): String {
    val zoneId = ZoneId.systemDefault()
    val localDateTime = this.atZone(zoneId).toLocalDateTime()

    return DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        .withLocale(Locale.getDefault())
        .format(localDateTime)
}

fun Instant.toLocalDateTime(): String {
    val zoneId = ZoneId.systemDefault()
    val localDateTime = this.atZone(zoneId).toLocalDateTime()

    return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
        .withLocale(Locale.getDefault())
        .format(localDateTime)
}

fun Instant.toLocalTime(): String {
    val zoneId = ZoneId.systemDefault()
    val localDateTime = this.atZone(zoneId).toLocalDateTime()

    return DateTimeFormatter.ofLocalizedTime(FormatStyle.MEDIUM)
        .withLocale(Locale.getDefault())
        .format(localDateTime)
}

fun LocalDateTime.toLocalString(): String {
    val locale = Locale.getDefault()
    val formatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withLocale(locale)
    return formatter.format(this)
}

/**
 * 消息时间显示：当天只显示时间（如 14:30），非当天显示「月日 + 时间」（如 5月20日 14:30）。
 */
fun LocalDateTime.toMessageTimeString(): String {
    val locale = Locale.getDefault()
    return if (this.toLocalDate() == LocalDate.now()) {
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(this)
    } else {
        this.toLocalString()
    }
}

fun LocalDate.toLocalString(includeYear: Boolean): String {
    val locale = Locale.getDefault()
    val formatter = if (includeYear) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    } else {
        if (isMonthFirstLocale(locale)) {
            // Month-day format (e.g., "Sep 20" for US English)
            DateTimeFormatterBuilder()
                .appendText(ChronoField.MONTH_OF_YEAR, TextStyle.SHORT)
                .appendLiteral(' ')
                .appendValue(ChronoField.DAY_OF_MONTH)
                .toFormatter(locale)
        } else {
            // Day-month format (e.g., "20 sep" for Swedish)
            DateTimeFormatterBuilder()
                .appendValue(ChronoField.DAY_OF_MONTH)
                .appendLiteral(' ')
                .appendText(ChronoField.MONTH_OF_YEAR, TextStyle.SHORT)
                .toFormatter(locale)
        }
    }

    return formatter.format(this)
}

private fun isMonthFirstLocale(locale: Locale): Boolean {
    val monthFirstCountries = setOf(
        "US", // 美国
        "PH", // 菲律宾
        "CA", // 加拿大(虽然魁北克可能使用日-月格式)
        "CN", // 中国
    )
    return monthFirstCountries.contains(locale.country)
}

/**
 * 消息时间标签的候选串（2.3.4）：从「信息最全」到「只留时间」按优先级排列。
 *
 * 为什么不是一条字符串：时间那一格宽度有限（它在操作行里只占一部分，右侧还要放三个 48dp
 * 按钮），跨天的完整年月日在 320dp / 200% 字号下必然换行，把图标挤得上下不齐。这里给出
 * 一个有序候选表，UI 用 [androidx.compose.ui.text.TextMeasurer] 从宽到窄挑第一条放得下的，
 * 所以「宽度不够就裁剪」是有序降级的，而不是让 Text 自己折行或省略号吃掉时间。
 *
 * 规则（与实机反馈一致）：
 * - 秒一律不显示，时钟固定 `HH:mm`（24 小时制，跨语言不随 FormatStyle 变成 12 小时带 AM/PM）；
 * - 今天 → `14:56`；
 * - 昨天 → `昨天 14:56`（词条走资源，`chat_page_today` / `chat_page_yesterday` 已有 9 语言译文）；
 * - 同年更早 → `12-07 14:56`；
 * - 跨年 → `2025-12-07 14:56`，放不下时先丢年份 → `12-07 14:56`，再丢日期 → `14:56`。
 */
fun chatTimeLabels(
    time: LocalDateTime,
    now: LocalDate,
    yesterdayWord: String,
    relativeFormat: String = "%1\$s %2\$s",
    locale: Locale = Locale.getDefault(),
): List<String> {
    val clock = time.format(DateTimeFormatter.ofPattern("HH:mm", locale))
    val date = time.toLocalDate()
    return when {
        date == now -> listOf(clock)
        date == now.minusDays(1) -> listOf(
            String.format(locale, relativeFormat, yesterdayWord, clock),
            clock,
        )
        date.year == now.year -> listOf(
            "${date.format(MM_DD)} $clock",
            clock,
        )
        else -> listOf(
            "${date.format(YEAR_MM_DD)} $clock",
            "${date.format(MM_DD)} $clock",
            clock,
        )
    }
}

private val MM_DD: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")
private val YEAR_MM_DD: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
