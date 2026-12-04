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

/**
 * 用量弹窗里的一行指标。
 *
 * 只放「是什么」，不放数值和文案：数值格式化在渲染层按语言来，这里留给 JVM 单测断言排版。
 */
internal enum class UsageMetric {
    Steps,
    TotalInput,
    TotalCached,
    CacheWrite,
    TotalOutput,
    Speed,
    Duration,
}

/** 计算排版所需的原始事实，避免测试为了一个布局去构造整个 UIMessage */
internal data class UsagePopupInput(
    val stepCount: Int,
    val total: TokenUsage?,
    val hasLastReportedContext: Boolean,
    val hasSpeed: Boolean,
    val hasDuration: Boolean,
)

/**
 * 用量弹窗的排版：默认视图只放一行关键数字，累计和分项折进「详情」。
 *
 * 用户反馈「用量统计弹窗繁琐」的原因是：一次生成的速度、耗时、步数、累计输入/输出、
 * 缓存读写、上下文占用全部平铺，其中一半是只有排障才看的数字。这里把它们分成两档，
 * 默认只留「这次跑了多快」，其余点开再看。
 */
internal data class UsagePopupLayout(
    /** 默认可见的一行数字，最多 2 个 */
    val headline: List<UsageMetric>,
    /** 折进「详情」的次要指标 */
    val details: List<UsageMetric>,
    /** 「只统计服务端回报」这句说明只在展开明细时出现，默认视图不再常驻一行注释 */
    val showsFootnote: Boolean,
)

internal fun usagePopupLayout(input: UsagePopupInput): UsagePopupLayout {
    val headline = buildList {
        if (input.hasSpeed) add(UsageMetric.Speed)
        if (input.hasDuration) add(UsageMetric.Duration)
    }
    // 累计值只在「多步」或「没有最近一次上下文」时才有意义，和原来 UsageDetails 的判断一致
    val total = input.total
    val showTotals = total != null && (input.stepCount > 1 || !input.hasLastReportedContext)
    val details = buildList {
        if (input.stepCount > 1) add(UsageMetric.Steps)
        if (showTotals && total != null) {
            add(UsageMetric.TotalInput)
            if (total.cachedTokens > 0) add(UsageMetric.TotalCached)
            if (total.cacheWriteTokens > 0) add(UsageMetric.CacheWrite)
            add(UsageMetric.TotalOutput)
        }
    }
    return UsagePopupLayout(
        headline = headline,
        details = details,
        showsFootnote = details.isNotEmpty(),
    )
}
