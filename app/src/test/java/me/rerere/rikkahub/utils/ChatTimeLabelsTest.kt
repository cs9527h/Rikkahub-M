package me.rerere.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

/**
 * 消息时间候选串的边界（2.3.4）。
 *
 * 单位是「候选表」：第一个是信息最全的，最后一个是必然放得下的 `HH:mm`。UI 按宽度挑，
 * 这里只验证文案本身——今天 / 昨天 / 同年更早 / 跨年 / 闰年 / 跨零点，以及「秒永不出现」。
 */
class ChatTimeLabelsTest {

    private val locale = Locale.SIMPLIFIED_CHINESE
    private val yesterday = "昨天"

    private fun labels(time: LocalDateTime, now: LocalDate) =
        chatTimeLabels(time, now, yesterdayWord = yesterday, locale = locale)

    @Test
    fun todayShowsOnlyTheClock() {
        val now = LocalDate.of(2026, 12, 8)
        assertEquals(listOf("14:56"), labels(LocalDateTime.of(2026, 12, 8, 14, 56, 7), now))
    }

    @Test
    fun todayMidnightIsStillToday() {
        val now = LocalDate.of(2026, 12, 8)
        assertEquals(listOf("00:00"), labels(LocalDateTime.of(2026, 12, 8, 0, 0, 0), now))
    }

    @Test
    fun yesterdayAt2359IsRelativeNotOlder() {
        val now = LocalDate.of(2026, 12, 8)
        assertEquals(
            listOf("昨天 23:59", "23:59"),
            labels(LocalDate.of(2026, 12, 7).atTime(23, 59, 59), now),
        )
    }

    @Test
    fun diesAtTheMidnightBoundary() {
        val now = LocalDate.of(2026, 12, 8)
        // 00:00 整是今天，前一秒必须已经是「昨天」
        assertEquals(listOf("00:00"), labels(LocalDateTime.of(2026, 12, 8, 0, 0, 0), now))
        assertEquals(
            listOf("昨天 23:59", "23:59"),
            labels(LocalDateTime.of(2026, 12, 7, 23, 59, 59), now),
        )
    }

    @Test
    fun sameYearOlderDateDropsTheYear() {
        // now = 12-09 时，12-07 既不是今天也不是昨天，但同年 → 只带月日
        val now = LocalDate.of(2026, 12, 9)
        assertEquals(
            listOf("12-07 14:56", "14:56"),
            labels(LocalDateTime.of(2026, 12, 7, 14, 56, 7), now),
        )
        assertEquals(
            listOf("03-05 09:07", "09:07"),
            labels(LocalDateTime.of(2026, 3, 5, 9, 7, 0), now),
        )
    }

    @Test
    fun crossYearKeepsTheYearButDropsItFirstWhenTooWide() {
        // 用年中做「现在」，让去年 12-31 既不是今天也不是昨天 → 必须走带年份那一档
        val now = LocalDate.of(2026, 6, 15)
        assertEquals(
            listOf("2025-12-31 23:59", "12-31 23:59", "23:59"),
            labels(LocalDateTime.of(2025, 12, 31, 23, 59, 0), now),
        )
    }

    @Test
    fun newYearMidnightYesterdayIsThePreviousYear() {
        val now = LocalDate.of(2026, 1, 1)
        assertEquals(
            listOf("昨天 00:00", "00:00"),
            labels(LocalDateTime.of(2025, 12, 31, 0, 0, 0), now),
        )
    }

    @Test
    fun leapDayIsFormattedWithoutSurprise() {
        // 闰日同年更早：3-05 的「现在」看 2-29，既不是今天也不是昨天
        assertEquals(
            listOf("02-29 14:56", "14:56"),
            labels(LocalDateTime.of(2024, 2, 29, 14, 56, 7), LocalDate.of(2024, 3, 5)),
        )
        // 闰日作为「昨天」也要走相对词（3-01 的昨天就是 2-29）
        assertEquals(
            listOf("昨天 14:56", "14:56"),
            labels(LocalDateTime.of(2024, 2, 29, 14, 56, 7), LocalDate.of(2024, 3, 1)),
        )
    }

    @Test
    fun secondsNeverAppearInAnyTier() {
        val now = LocalDate.of(2026, 12, 8)
        val samples = listOf(
            LocalDateTime.of(2026, 12, 8, 14, 56, 7),
            LocalDateTime.of(2026, 12, 7, 14, 56, 7),
            LocalDateTime.of(2026, 3, 5, 9, 7, 59),
            LocalDateTime.of(2025, 12, 31, 23, 59, 59),
        )
        samples.forEach { time ->
            labels(time, now).forEach { label ->
                assertFalse("候选串不应出现秒：$label", Regex(":.*:\\d{2}").containsMatchIn(label))
            }
        }
    }

    @Test
    fun theLastTierIsAlwaysTheClockItself() {
        val now = LocalDate.of(2026, 12, 8)
        listOf(
            LocalDateTime.of(2026, 12, 8, 14, 56, 7),
            LocalDateTime.of(2026, 12, 7, 14, 56, 7),
            LocalDateTime.of(2026, 3, 5, 9, 7, 0),
            LocalDateTime.of(2025, 12, 31, 23, 59, 0),
        ).forEach { time ->
            assertEquals("HH:mm", 5, labels(time, now).last().length)
            assertTrue(labels(time, now).last().contains(":"))
        }
    }

    @Test
    fun relativeFormatIsLocalizable() {
        // 资源里只有一条 "%1$s %2$s"，顺序可被翻译改写；这里验占位符替换生效
        val now = LocalDate.of(2026, 12, 8)
        val result = chatTimeLabels(
            time = LocalDateTime.of(2026, 12, 7, 14, 56, 7),
            now = now,
            yesterdayWord = "Yesterday",
            relativeFormat = "%1\$s — %2\$s",
            locale = Locale.US,
        )
        assertEquals("Yesterday — 14:56", result.first())
    }
}
