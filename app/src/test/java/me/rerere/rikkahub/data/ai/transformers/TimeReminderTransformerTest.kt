package me.rerere.rikkahub.data.ai.transformers

import kotlinx.datetime.LocalDateTime
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeReminderTransformerTest {

    private fun userMessage(text: String, createdAt: LocalDateTime) = UIMessage(
        role = MessageRole.USER,
        parts = listOf(UIMessagePart.Text(text)),
        createdAt = createdAt,
    )

    private fun assistantMessage(createdAt: LocalDateTime) = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = listOf(UIMessagePart.Text("reply")),
        createdAt = createdAt,
    )

    private fun getMessageText(msg: UIMessage): String =
        msg.parts.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }

    @Test
    fun `single message should inject current time before first user message`() {
        val messages = listOf(userMessage("Hello", LocalDateTime(2026, 2, 22, 10, 0, 0)))
        val result = applyTimeReminder(messages)
        assertEquals(2, result.size)
        assertTrue(result[0].isSynthetic)
        assertTrue(getMessageText(result[0]).contains("<time_reminder>"))
        assertFalse(getMessageText(result[0]).contains("since last message"))
        assertEquals("Hello", getMessageText(result[1]))
    }

    @Test
    fun `gap less than 1 hour should not inject`() {
        val messages = listOf(
            userMessage("Hello", LocalDateTime(2026, 2, 22, 10, 0, 0)),
            userMessage("World", LocalDateTime(2026, 2, 22, 10, 30, 0)), // 30 分钟
        )
        val result = applyTimeReminder(messages)
        assertEquals(3, result.size)
        assertEquals("World", getMessageText(result[2]))
    }

    @Test
    fun `gap exactly 1 hour should not inject`() {
        val messages = listOf(
            userMessage("Hello", LocalDateTime(2026, 2, 22, 10, 0, 0)),
            userMessage("World", LocalDateTime(2026, 2, 22, 11, 0, 0)), // 恰好 1 小时
        )
        val result = applyTimeReminder(messages)
        assertEquals(3, result.size)
        assertEquals("World", getMessageText(result[2]))
    }

    @Test
    fun `gap more than 1 hour should inject time reminder before second message`() {
        val messages = listOf(
            userMessage("Hello", LocalDateTime(2026, 2, 22, 10, 0, 0)),
            userMessage("World", LocalDateTime(2026, 2, 22, 12, 0, 0)), // 2 小时
        )
        val result = applyTimeReminder(messages)
        assertEquals(4, result.size)
        // 注入消息在原第二条之前
        val injected = getMessageText(result[2])
        assertTrue(injected.contains("<time_reminder>"))
        assertTrue(injected.contains("since last message"))
        assertEquals("World", getMessageText(result[3]))
    }

    @Test
    fun `injected message should contain day of week and gap in hours`() {
        val messages = listOf(
            userMessage("Hello", LocalDateTime(2026, 2, 22, 10, 0, 0)),
            userMessage("World", LocalDateTime(2026, 2, 22, 12, 0, 0)), // 2 小时
        )
        val result = applyTimeReminder(messages)
        val injected = getMessageText(result[2])
        // 星期几和时间之间有逗号分隔
        assertTrue(injected.contains(","))
        assertTrue(injected.contains("2 h since last message"))
    }

    @Test
    fun `gap in days should format correctly`() {
        val messages = listOf(
            userMessage("Hello", LocalDateTime(2026, 2, 20, 10, 0, 0)),
            userMessage("World", LocalDateTime(2026, 2, 22, 10, 0, 0)), // 2 天
        )
        val result = applyTimeReminder(messages)
        val injected = getMessageText(result[2])
        assertTrue(injected.contains("2 d since last message"))
    }

    @Test
    fun `multiple large gaps should inject multiple reminders`() {
        val messages = listOf(
            userMessage("Msg 1", LocalDateTime(2026, 2, 20, 10, 0, 0)),
            userMessage("Msg 2", LocalDateTime(2026, 2, 21, 10, 0, 0)), // 1 天
            userMessage("Msg 3", LocalDateTime(2026, 2, 22, 10, 0, 0)), // 1 天
        )
        val result = applyTimeReminder(messages)
        assertEquals(6, result.size) // 3 条原始 + 首条时间提醒 + 2 条间隔提醒
        assertTrue(getMessageText(result[0]).contains("<time_reminder>"))
        assertEquals("Msg 1", getMessageText(result[1]))
        assertTrue(getMessageText(result[2]).contains("<time_reminder>"))
        assertEquals("Msg 2", getMessageText(result[3]))
        assertTrue(getMessageText(result[4]).contains("<time_reminder>"))
        assertEquals("Msg 3", getMessageText(result[5]))
    }

    @Test
    fun `custom interval should use strict threshold and format minutes`() {
        val messages = listOf(
            userMessage("Hello", LocalDateTime(2026, 2, 22, 10, 0, 0)),
            userMessage("World", LocalDateTime(2026, 2, 22, 10, 30, 0)),
        )
        assertEquals(3, applyTimeReminder(messages, intervalMinutes = 30).size)
        val result = applyTimeReminder(messages, intervalMinutes = 15)
        assertEquals(4, result.size)
        assertTrue(getMessageText(result[2]).contains("30 min since last message"))
    }

    @Test
    fun `large interval should not overflow or inject prematurely`() {
        val messages = listOf(
            userMessage("Hello", LocalDateTime(2026, 2, 22, 10, 0, 0)),
            userMessage("World", LocalDateTime(2026, 2, 22, 12, 0, 0)),
        )
        assertEquals(3, applyTimeReminder(messages, intervalMinutes = 180).size)
        assertEquals(3, applyTimeReminder(messages, intervalMinutes = Int.MAX_VALUE).size)
    }

    @Test
    fun `interleaved assistant reply does not shorten the user-to-user gap`() {
        // 用户 10:00 发问，助手慢到 12:05 才回复，用户 12:10 接着说。
        // 离开空档应按上一条用户消息（10:00）算，而不是紧邻的助手回复（12:05）。
        val messages = listOf(
            userMessage("Hello", LocalDateTime(2026, 2, 22, 10, 0, 0)),
            assistantMessage(LocalDateTime(2026, 2, 22, 12, 5, 0)),
            userMessage("World", LocalDateTime(2026, 2, 22, 12, 10, 0)),
        )
        val result = applyTimeReminder(messages)
        // 首条时间提醒 + 两条原始消息 + 第二条用户消息前的间隔提醒
        assertEquals(5, result.size)
        val injected = getMessageText(result[3])
        assertTrue(injected.contains("<time_reminder>"))
        assertTrue(injected.contains("since last message"))
        // 10:00 → 12:10 约 2 小时，不是按 12:05 → 12:10 算出的 5 分钟
        assertTrue(injected.contains("2 h since last message"))
    }

    @Test
    fun `context checkpoint does not become the gap anchor`() {
        // 压缩检查点也是 role=USER 的一条消息，但 createdAt 是压缩发生的时刻（12:00），
        // 不是用户开口的时刻。锚点必须落回 10:00 那条真实用户消息，否则 2.5 小时的空档被算成 30 分钟。
        val messages = listOf(
            userMessage("Hello", LocalDateTime(2026, 2, 22, 10, 0, 0)),
            assistantMessage(LocalDateTime(2026, 2, 22, 10, 1, 0)),
            UIMessage(
                role = MessageRole.USER,
                parts = listOf(UIMessagePart.Text("[summary]")),
                createdAt = LocalDateTime(2026, 2, 22, 12, 0, 0),
                isContextCheckpoint = true,
            ),
            assistantMessage(LocalDateTime(2026, 2, 22, 12, 0, 30)),
            userMessage("World", LocalDateTime(2026, 2, 22, 12, 30, 0)),
        )
        val result = applyTimeReminder(messages)
        val injected = result.filter { it.isSynthetic }
        assertEquals(2, injected.size)
        // 第二条提醒紧跟在最后一条用户消息之前，间隔按 10:00 → 12:30 算
        assertEquals("World", getMessageText(result.last()))
        assertTrue(getMessageText(result[result.size - 2]).contains("2 h since last message"))
    }

    @Test
    fun `notice only user message does not become the gap anchor`() {
        // 运行时通知单独占一条 role=USER 的消息，不是用户发言，不能把空档切断。
        val messages = listOf(
            userMessage("Hello", LocalDateTime(2026, 2, 22, 10, 0, 0)),
            assistantMessage(LocalDateTime(2026, 2, 22, 10, 1, 0)),
            UIMessage(
                role = MessageRole.USER,
                parts = listOf(UIMessagePart.Notice(title = "event", text = "<notice>event</notice>")),
                createdAt = LocalDateTime(2026, 2, 22, 10, 2, 0),
            ),
            assistantMessage(LocalDateTime(2026, 2, 22, 10, 3, 0)),
            userMessage("World", LocalDateTime(2026, 2, 22, 12, 10, 0)),
        )
        val result = applyTimeReminder(messages)
        assertEquals("World", getMessageText(result.last()))
        assertTrue(getMessageText(result[result.size - 2]).contains("2 h since last message"))
    }

    @Test
    fun `request with only a checkpoint still gets the current time reminder`() {
        // 只剩压缩检查点 + 助手续写的请求（压缩在一轮中途发生）里没有真实用户发言，
        // 此时退回所有用户消息，保住「当前时间」这条提示。
        val messages = listOf(
            UIMessage(
                role = MessageRole.USER,
                parts = listOf(UIMessagePart.Text("[summary]")),
                createdAt = LocalDateTime(2026, 2, 22, 12, 0, 0),
                isContextCheckpoint = true,
            ),
            assistantMessage(LocalDateTime(2026, 2, 22, 12, 0, 30)),
        )
        val result = applyTimeReminder(messages)
        assertEquals(3, result.size)
        assertTrue(result[0].isSynthetic)
        assertTrue(getMessageText(result[0]).contains("<time_reminder>"))
    }

    @Test
    fun `empty messages should return empty`() {
        val result = applyTimeReminder(emptyList())
        assertEquals(0, result.size)
    }
}
