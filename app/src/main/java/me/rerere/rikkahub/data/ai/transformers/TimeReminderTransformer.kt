package me.rerere.rikkahub.data.ai.transformers

import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.utils.toLocalDateTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.time.toJavaInstant

/**
 * 时间提醒注入转换器
 *
 * 在时间间隔较大的消息之前自动注入 <time_reminder>，帮助 AI 了解对话的时间间隔
 */
object TimeReminderTransformer : InputMessageTransformer {
    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        if (!ctx.assistant.enableTimeReminder) return messages
        return applyTimeReminder(messages, ctx.assistant.timeReminderIntervalMinutes)
    }
}

internal fun applyTimeReminder(
    messages: List<UIMessage>,
    intervalMinutes: Int = 60,
): List<UIMessage> {
    val thresholdSeconds = intervalMinutes.coerceAtLeast(1).toLong() * 60
    val result = mutableListOf<UIMessage>()
    val tz = TimeZone.currentSystemDefault()

    // 锚点只认真实用户发言（见 [isRealUserTurn]）；整段请求里一条都没有时（只剩压缩检查点 +
    // 续写提示）退回所有用户消息，至少保住「当前时间」这条提示不被吞掉。
    val anchorOnRealUser = messages.any { it.isRealUserTurn }

    var firstUserFound = false
    var lastUserInstant: Instant? = null
    for (current in messages) {
        if (current.role == MessageRole.USER && (!anchorOnRealUser || current.isRealUserTurn)) {
            val currInstant = current.createdAt.toInstant(tz)
            if (!firstUserFound) {
                firstUserFound = true
                result.add(buildTimeReminderMessage(null, currInstant))
            } else {
                // 间隔按上一条用户消息算：真实会话里两条用户消息之间夹着助手回复，不能拿紧邻的
                // 助手消息时间戳当锚点——长回复会把用户离开的空档算短，漏掉该注入的时间提醒。
                val prevInstant = lastUserInstant!!
                val gapSeconds = (currInstant - prevInstant).inWholeSeconds

                if (gapSeconds > thresholdSeconds) {
                    result.add(buildTimeReminderMessage(gapSeconds, currInstant))
                }
            }
            lastUserInstant = currInstant
        }
        result.add(current)
    }

    return result
}

/**
 * 真实用户发言：用户本人说的话。
 *
 * 压缩检查点（`isContextCheckpoint`）在请求里同样是 role=USER 的一条消息，取的是最后一次压缩
 * 发生的时刻；运行时通知（只有 `Notice` 的消息）与各转换器插入的合成消息也一样。它们的
 * `createdAt` 是「系统此刻」，不是用户开口的时刻，拿它们当锚点会把用户离开的空档算短——
 * 和用紧邻助手回复当锚点是同一类错误。
 */
private val UIMessage.isRealUserTurn: Boolean
    get() = role == MessageRole.USER && !isSynthetic && !isNoticeOnly && !isContextCheckpoint

private fun buildTimeReminderMessage(gapSeconds: Long?, instant: Instant): UIMessage {
    val javaInstant = instant.toJavaInstant()
    val dayOfWeek = javaInstant.atZone(ZoneId.systemDefault()).dayOfWeek
        .getDisplayName(TextStyle.FULL, Locale.getDefault())
    val timeStr = javaInstant.toLocalDateTime()
    val content = if (gapSeconds != null) {
        val gapText = formatGap(gapSeconds)
        "<time_reminder>Current time: $dayOfWeek, $timeStr ($gapText since last message)</time_reminder>"
    } else {
        "<time_reminder>Current time: $dayOfWeek, $timeStr</time_reminder>"
    }
    return UIMessage.user(content).copy(isSynthetic = true)
}

private fun formatGap(seconds: Long): String {
    return when {
        seconds < 3600 -> "${seconds / 60} min"
        seconds < 86400 -> "${seconds / 3600} h"
        else -> "${seconds / 86400} d"
    }
}
