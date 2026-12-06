package me.rerere.rikkahub.data.dailyquote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** 每日一句的时段键：每天 12:00 与 00:00 换一次，跨时区/跨月不能漂。 */
class DailyQuoteSlotsTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    private fun at(hour: Int, minute: Int = 0, second: Int = 0, day: Int = 6): Instant =
        ZonedDateTime.of(2026, 12, day, hour, minute, second, 0, zone).toInstant()

    @Test
    fun `before noon and after noon are different slots on the same day`() {
        assertEquals("2026-12-06-AM", DailyQuoteSlots.slotKey(at(11, 59), zone))
        assertEquals("2026-12-06-PM", DailyQuoteSlots.slotKey(at(12, 0), zone))
        assertEquals("2026-12-06-PM", DailyQuoteSlots.slotKey(at(23, 59), zone))
    }

    @Test
    fun `midnight starts the next day slot`() {
        assertEquals("2026-12-07-AM", DailyQuoteSlots.slotKey(at(0, 0, day = 7), zone))
    }

    @Test
    fun `next boundary is noon before noon and midnight after`() {
        val almostNoon = DailyQuoteSlots.millisUntilNextSlot(at(11, 59, 59).plusMillis(1), zone)
        assertTrue("11:59:59.001 距中午应约 999ms，实际 $almostNoon", almostNoon in 900L..1_000L)
        val beforeNoon = DailyQuoteSlots.millisUntilNextSlot(at(11, 0), zone)
        assertEquals(60 * 60 * 1000L, beforeNoon)
        val afterNoon = DailyQuoteSlots.millisUntilNextSlot(at(13, 0), zone)
        assertEquals(11 * 60 * 60 * 1000L, afterNoon)
    }

    @Test
    fun `delay is never shorter than a minute`() {
        val justBefore = at(11, 59, second = 59).plusMillis(900)
        assertTrue(DailyQuoteSlots.millisUntilNextSlot(justBefore, zone) >= 60_000L)
    }

    @Test
    fun `period label follows local hour`() {
        assertEquals("中午", DailyQuoteSlots.periodLabel(at(11), zone))
        assertEquals("深夜", DailyQuoteSlots.periodLabel(at(12), zone))
    }
}
