package me.rerere.rikkahub.ui.components.message

import me.rerere.ai.core.TokenUsage

/** Counts stored with the reply. Null fields mean missing data, not zero or an estimate. */
internal data class RecordedMessageTokenUsage(
    val total: TokenUsage?,
    val lastReportedContext: TokenUsage?,
)

/**
 * A modern reply can keep the most recently reported usage even when a newer request returned none.
 * An older reply without explicit context can reuse its total only when known to have one request.
 */
internal fun selectRecordedMessageTokenUsage(
    total: TokenUsage?,
    lastReported: TokenUsage?,
    stepCount: Int?,
): RecordedMessageTokenUsage? {
    if (total == null && lastReported == null) return null
    return RecordedMessageTokenUsage(
        total = total,
        lastReportedContext = lastReported ?: total.takeIf { stepCount == 1 },
    )
}
