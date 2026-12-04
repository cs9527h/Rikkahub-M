package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import kotlinx.coroutines.launch
import kotlinx.datetime.toJavaLocalDateTime
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.TokenUsageSource
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.resolveUsageSource
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Layers01
import me.rerere.hugeicons.stroke.Repeat
import me.rerere.hugeicons.stroke.Zap
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.utils.formatNumber
import me.rerere.rikkahub.utils.toFixed
import java.text.NumberFormat
import java.time.Duration

/**
 * 显示消息的技术统计信息（如 token 使用量），点击查看详情
 *
 * 多轮工具调用时 usage 是已回报步骤的累计值，行内只显示最近一次有回报的上下文占用。
 *
 * Provider 一次都没回报 usage 时，行内改显示本地估算并带 ≈ 标记（见
 * [me.rerere.ai.ui.resolveUsageSource]）；估算不出来才说未上报，两者不会混在一起。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatMessageNerdLine(
    message: UIMessage,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f),
) {
    val settings = LocalSettings.current
    if (!settings.displaySetting.showTokenUsage || message.role != MessageRole.ASSISTANT) return
    val usage = selectRecordedMessageTokenUsage(message.usage, message.lastUsage, message.stepCount)
    if (usage == null) {
        // 尚未完成的流式回复可能稍后才有 usage。已结束后：能本地估算就带 ≈ 标出来，
        // 估不出来就明确写未上报——不把未知当零，也不让估算冒充服务端回报的数值。
        if (message.finishedAt == null) return
        val source = remember(message) { message.resolveUsageSource() }
        val estimated = source.estimatedTokens?.takeIf { source.source == TokenUsageSource.Estimated }
        val label = if (estimated != null) {
            stringResource(R.string.chat_message_usage_estimated, estimated.formatNumber())
        } else {
            stringResource(R.string.chat_message_usage_not_reported)
        }
        val duration = message.usageDurationMillis()
        val text = if (duration == null) label else {
            val durationLabel = stringResource(R.string.chat_message_usage_duration)
            "$label · $durationLabel ${(duration / 1000f).toFixed(1)}s"
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = modifier,
        )
        return
    }

    val stats = remember(message) { message.nerdStats(usage) }
    // 消息里的模型快照不带上下文窗口，只能从设置里按 ID 找；模型被删了就不显示窗口大小
    val contextLength = remember(settings.providers, message.modelId) {
        settings.findModelById(message.modelId)?.contextLength?.takeIf { it > 0 }
    }
    val tooltipState = rememberTooltipState(isPersistent = true)
    val scope = rememberCoroutineScope()

    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = {
            RichTooltip(
                title = { Text(stringResource(R.string.chat_message_usage_title)) },
            ) {
                UsageDetails(stats, contextLength)
            }
        },
        state = tooltipState,
        enableUserInput = false,
        modifier = modifier,
    ) {
        ProvideTextStyle(MaterialTheme.typography.labelSmall.copy(color = color)) {
            CompositionLocalProvider(LocalContentColor provides color) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { scope.launch { tooltipState.show() } }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    if (stats.steps > 1) {
                        StatsItem(
                            icon = { StatsIcon(HugeIcons.Repeat, stringResource(R.string.chat_message_usage_step_count)) },
                            content = { Text(text = stringResource(R.string.chat_message_usage_steps, stats.steps)) }
                        )
                    }
                    if (stats.tps != null) {
                        StatsItem(
                            icon = { StatsIcon(HugeIcons.Zap, stringResource(R.string.chat_message_usage_speed)) },
                            content = { Text(text = "${stats.tps.toFixed(1)} tok/s") }
                        )
                    }
                    StatsItem(
                        icon = { StatsIcon(HugeIcons.Layers01, stringResource(R.string.chat_message_usage_context)) },
                        content = {
                            val contextTokens = stats.contextTokens
                            Text(
                                text = if (contextTokens != null) {
                                    stringResource(R.string.chat_message_usage_context_short, contextTokens.formatNumber())
                                } else {
                                    stringResource(R.string.chat_message_usage_context_not_reported)
                                },
                            )
                        }
                    )
                }
            }
        }
    }
}

/**
 * 用量弹窗的正文。
 *
 * 用户反馈「用量统计弹窗繁琐」：之前把上下文占用、步数、累计输入/输出、缓存读写、
 * 速度、耗时全部平铺，还常驻一句「只统计服务端回报」的说明。现在默认只留上下文条
 * 和一行速度/耗时，其余点「详情」再看（分段规则见 [usagePopupLayout]，有 JVM 用例守着）。
 */
@Composable
private fun UsageDetails(stats: NerdStats, contextLength: Int?) {
    val spacing = RmTheme.spacing
    val layout = remember(stats) {
        usagePopupLayout(
            UsagePopupInput(
                stepCount = stats.steps,
                total = stats.total,
                hasLastReportedContext = stats.lastUsage != null,
                hasSpeed = stats.tps != null,
                hasDuration = stats.durationMillis != null,
            )
        )
    }
    // 展开状态跟着弹窗走：每次重新打开都是紧凑视图，不记住上一次的「详情」
    var detailsExpanded by remember { mutableStateOf(false) }

    Column(
        verticalArrangement = Arrangement.spacedBy(spacing.inlineGap.value),
        modifier = Modifier.padding(vertical = spacing.messageActionRowPadding.value),
    ) {
        stats.lastUsage?.let { lastUsage ->
            ContextUsageBar(lastUsage = lastUsage, contextLength = contextLength)
        }
        if (layout.headline.isNotEmpty()) {
            // 紧凑数字行：tok/s 和秒自带单位，不再各占一行「速度：…」「耗时：…」
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.messageActionGap.value)) {
                layout.headline.fastForEachIndexed { index, metric ->
                    if (index > 0) {
                        Text(
                            text = "·",
                            color = LocalContentColor.current.copy(alpha = 0.7f),
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = usageMetricValue(metric, stats),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }
        }
        if (layout.details.isNotEmpty()) {
            TextButton(
                onClick = { detailsExpanded = !detailsExpanded },
                contentPadding = PaddingValues(horizontal = spacing.messageActionRowPadding.value),
            ) {
                Icon(
                    imageVector = if (detailsExpanded) HugeIcons.ArrowDown01 else HugeIcons.ArrowRight01,
                    contentDescription = null,
                    modifier = Modifier.size(RmTheme.sizes.icon.dp),
                )
                Spacer(Modifier.width(spacing.messageActionGap.value))
                Text(
                    text = stringResource(R.string.chat_message_usage_details),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            if (detailsExpanded) {
                layout.details.fastForEach { metric ->
                    UsageDetailRow(usageMetricLabel(metric), usageMetricValue(metric, stats))
                }
                if (layout.showsFootnote) {
                    Text(
                        text = stringResource(R.string.chat_message_usage_recorded_only),
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalContentColor.current.copy(alpha = 0.7f),
                    )
                }
            }
        }
    }
}

/** 指标的显示名：文案只在渲染层取，[usagePopupLayout] 只决定「显示哪些」 */
@Composable
private fun usageMetricLabel(metric: UsageMetric): String = stringResource(
    when (metric) {
        UsageMetric.Steps -> R.string.chat_message_usage_step_count
        UsageMetric.TotalInput -> R.string.chat_message_usage_total_input
        UsageMetric.TotalCached -> R.string.chat_message_usage_total_cached
        UsageMetric.CacheWrite -> R.string.chat_message_usage_cache_write
        UsageMetric.TotalOutput -> R.string.chat_message_usage_total_output
        UsageMetric.Speed -> R.string.chat_message_usage_speed
        UsageMetric.Duration -> R.string.chat_message_usage_duration
    }
)

/** 指标的值。`tok/s`、`s` 自带单位，所以折进第一行时不必再带标签。 */
private fun usageMetricValue(metric: UsageMetric, stats: NerdStats): String = when (metric) {
    UsageMetric.Steps -> stats.steps.toString()
    UsageMetric.TotalInput -> stats.total?.promptTokens?.exact().orEmpty()
    UsageMetric.TotalCached -> stats.total?.cachedTokens?.exact().orEmpty()
    UsageMetric.CacheWrite -> stats.total?.cacheWriteTokens?.exact().orEmpty()
    UsageMetric.TotalOutput -> stats.total?.completionTokens?.exact().orEmpty()
    UsageMetric.Speed -> "${stats.tps?.toFixed(1)} tok/s"
    UsageMetric.Duration -> "${((stats.durationMillis ?: 0L) / 1000f).toFixed(1)}s"
}

private data class UsageSegment(val label: String, val tokens: Int, val color: Color)

/**
 * 最近一次有记录的上下文占用：缓存命中、未命中的输入、输出依次排开，剩下的是窗口里的空余
 */
@Composable
private fun ContextUsageBar(
    lastUsage: TokenUsage,
    contextLength: Int?,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val uncached = (lastUsage.promptTokens - lastUsage.cachedTokens - lastUsage.cacheWriteTokens).coerceAtLeast(0)
    val segments = listOf(
        UsageSegment(stringResource(R.string.chat_message_usage_cached), lastUsage.cachedTokens, colorScheme.primary),
        UsageSegment(stringResource(R.string.chat_message_usage_cache_write), lastUsage.cacheWriteTokens, colorScheme.secondary),
        UsageSegment(stringResource(R.string.chat_message_usage_uncached), uncached, colorScheme.primary.copy(alpha = 0.45f)),
        UsageSegment(stringResource(R.string.chat_message_usage_output), lastUsage.completionTokens, colorScheme.tertiary),
    ).filter { it.tokens > 0 }
    val contextTokens = lastUsage.promptTokens + lastUsage.completionTokens
    // 窗口未知或已经超出时，占用本身铺满整条
    val capacity = maxOf(contextLength ?: 0, contextTokens, 1)
    val hasFreeSpace = capacity > contextTokens
    val trackColor = colorScheme.surfaceContainerHighest

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier,
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.chat_message_usage_last_reported_context),
                color = LocalContentColor.current.copy(alpha = 0.7f),
                modifier = Modifier.weight(1f),
            )
            if (contextLength != null) {
                val fraction = contextTokens.toFloat() / contextLength
                Text(
                    text = "${contextTokens.formatNumber()} / ${contextLength.formatNumber()} · ${(fraction * 100).toFixed(0)}%",
                    color = if (fraction >= 0.9f) colorScheme.error else Color.Unspecified,
                )
            } else {
                Text(text = contextTokens.exact())
            }
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
        ) {
            val gap = 2.dp.toPx()
            val radius = CornerRadius(size.height / 2)
            // 每段之间留出间隔；还有空余时最后一段和空余之间也要留
            val gaps = if (hasFreeSpace) segments.size else segments.size - 1
            val available = size.width - gap * gaps
            var x = 0f
            segments.forEach { segment ->
                if (x >= size.width) return@forEach
                // 太小的段至少画成一个圆点，不然看不出来
                val width = (segment.tokens.toFloat() / capacity * available).coerceAtLeast(size.height)
                drawRoundRect(
                    color = segment.color,
                    topLeft = Offset(x, 0f),
                    size = Size(width.coerceAtMost(size.width - x), size.height),
                    cornerRadius = radius,
                )
                x += width + gap
            }
            if (hasFreeSpace && x < size.width) {
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(x, 0f),
                    size = Size(size.width - x, size.height),
                    cornerRadius = radius,
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            segments.forEach { segment ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(segment.color, CircleShape)
                    )
                    Text(
                        text = "${segment.label} ${segment.tokens.exact()}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun UsageDetailRow(label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.Start),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = label,
            color = LocalContentColor.current.copy(alpha = 0.7f),
            modifier = Modifier.weight(1f),
        )
        Text(text = value)
    }
}

@Composable
private fun StatsIcon(imageVector: ImageVector, contentDescription: String) {
    Icon(
        imageVector = imageVector,
        contentDescription = contentDescription,
        modifier = Modifier.size(12.dp)
    )
}

@Composable
fun StatsItem(
    icon: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        icon()
        content()
    }
}

private data class NerdStats(
    val total: TokenUsage?,
    val lastUsage: TokenUsage?,
    val steps: Int,
    val contextTokens: Int?,
    val durationMillis: Long?,
    val tps: Float?,
)

private fun UIMessage.nerdStats(usage: RecordedMessageTokenUsage): NerdStats {
    val last = usage.lastReportedContext
    val durationMillis = usageDurationMillis()
    return NerdStats(
        total = usage.total,
        lastUsage = last,
        steps = stepCount ?: 1,
        contextTokens = last?.let { it.promptTokens + it.completionTokens },
        durationMillis = durationMillis,
        tps = durationMillis?.let { duration -> usage.total?.completionTokens?.toFloat()?.div(duration)?.times(1000) },
    )
}

// 旧消息没有记录生成耗时时可以显示可计算的经过时间，不据此推算 Token 数。
private fun UIMessage.usageDurationMillis(): Long? = finishedAt?.let { finishedAt ->
    generationTimeMs ?: Duration.between(
        createdAt.toJavaLocalDateTime(),
        finishedAt.toJavaLocalDateTime()
    ).toMillis()
}?.takeIf { it > 0 }

private fun Int.exact(): String = NumberFormat.getIntegerInstance().format(this)
