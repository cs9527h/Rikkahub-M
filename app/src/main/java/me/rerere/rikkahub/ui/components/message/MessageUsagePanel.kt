package me.rerere.rikkahub.ui.components.message

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.InformationCircle
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.CacheUsage
import me.rerere.rikkahub.data.ai.ContextOccupancy
import me.rerere.rikkahub.ui.components.ui.PanelAdaptivePolicy
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.utils.formatNumber
import me.rerere.rikkahub.utils.toFixed

/**
 * 用量统计面板（RM-014）。
 *
 * 旧版把说明文字、分段条、七行明细一起塞进一个锚定在消息行上方的 tooltip：
 * 一打开就盖住正文，窄屏上说明文字断成三行，命中率要靠自己从「缓存 / 未命中」心算。
 *
 * 现在改成底部面板，按「一眼能读懂的三个结论 → 明细 → 口径说明」排列：
 * 1. 上下文占用：`144.1K / 1M` + 一条 4dp 的细进度条；
 * 2. 缓存命中率：单独一行给出百分比（公式见 [CacheUsage]），不再和上下文混在一起；
 * 3. 生成速度 / 生成耗时：屏幕够宽横排，窄屏或大字号自动竖排。
 *
 * 说明文字默认收起，只在点信息图标后展开；面板高度按可用高度封顶，超出内部滚动，
 * 不会再顶出屏幕。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessageUsageSheet(
    data: MessageUsagePanelData,
    onDismissRequest: () -> Unit,
) {
    val list = RmTheme.list
    // 高度上限跟屏幕走，而不是写死 400dp：小屏不顶出边界，平板也不会成一条缝
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * list.menuMaxHeightFraction
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        MessageUsageContent(
            data = data,
            maxHeight = maxHeight,
        )
    }
}

@Composable
internal fun MessageUsageContent(
    data: MessageUsagePanelData,
    maxHeight: Dp,
) {
    val spacing = RmTheme.spacing
    val list = RmTheme.list
    var notesExpanded by rememberSaveable { mutableStateOf(false) }
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .verticalScroll(scrollState)
            .padding(horizontal = list.panelHorizontalPadding.dp)
            .padding(top = list.panelTopPadding.dp, bottom = RmSpace.Lg.value),
        verticalArrangement = Arrangement.spacedBy(RmSpace.Lg.value),
    ) {
        Header(
            notesExpanded = notesExpanded,
            onToggleNotes = { notesExpanded = !notesExpanded },
        )

        data.context?.let { ContextSection(it) }

        // 没有缓存回报时也要出现：显示「未上报」，而不是把整段藏起来让人以为没有缓存功能
        CacheSection(
            cache = data.cache,
            outputTokens = data.outputTokens,
            reasoningTokens = data.reasoningTokens,
        )

        SpeedAndDuration(data)

        if (data.showsTotals) {
            TotalsSection(data)
        }

        AnimatedVisibility(visible = notesExpanded) {
            CalculationNotes()
        }
    }
}

@Composable
private fun Header(
    notesExpanded: Boolean,
    onToggleNotes: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(R.string.chat_message_usage_panel_title),
            style = MaterialTheme.typography.titleMediumEmphasized,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = onToggleNotes,
            colors = IconButtonDefaults.iconButtonColors(
                contentColor = if (notesExpanded) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            ),
        ) {
            Icon(
                imageVector = HugeIcons.InformationCircle,
                contentDescription = stringResource(
                    if (notesExpanded) {
                        R.string.chat_message_usage_panel_collapse_notes
                    } else {
                        R.string.chat_message_usage_panel_expand_notes
                    }
                ),
                modifier = Modifier.size(RmTheme.sizes.iconLarge.dp),
            )
        }
    }
}

@Composable
private fun ContextSection(context: ContextOccupancy) {
    val colors = MaterialTheme.colorScheme
    val percent = context.percent
    val fraction = context.fraction
    val animatedFraction by animateFloatAsState(
        targetValue = fraction?.coerceIn(0f, 1f) ?: 0f,
        animationSpec = RmTheme.motion.spatialDefault.spec<Float>(),
        label = "contextFraction",
    )
    val indicatorColor = when {
        fraction == null -> colors.outline
        fraction >= 0.9f -> colors.error
        else -> colors.primary
    }

    // 标签独占一行、数值独占一行：窄屏和 200% 字号下也不会出现「标签被数字挤掉」的怪断行
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        Text(
            text = stringResource(R.string.chat_message_usage_panel_context),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
        // 数值 + 百分比：窄屏 / 大字号下竖排（数值一行、百分比一行），宽屏并排。
        // 依据与 SpeedAndDuration 同一套 PanelAdaptivePolicy，不另造阈值。
        // 原来用 Row，320dp + 200% 字号下 titleMediumEmphasized 的 "145.3K / 1M" 已经把整行占满，
        // maxLines = 1 直接横向溢出，百分比被挤没（模拟器用例 narrowScreenAtTwoHundredPercent… 抓到）。
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val stacked = PanelAdaptivePolicy.axisForMetrics(
                availableWidthDp = maxWidth.value,
                fontScale = LocalDensity.current.fontScale,
            ) == PanelAdaptivePolicy.Axis.Vertical
            val line: @Composable () -> Unit = {
                ContextValueText(context = context)
                when {
                    percent != null -> Text(
                        text = "$percent%",
                        style = MaterialTheme.typography.labelLarge,
                        color = indicatorColor,
                        maxLines = 1,
                    )

                    context.windowTokens == null -> Text(
                        text = stringResource(R.string.chat_message_usage_panel_window_unknown),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) { line() }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                ) { line() }
            }
        }
        // 4dp 的细进度条：只表达比例，不抢正文的视觉重量
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(RmTheme.list.progressTrackHeight.dp)
                .clip(CircleShape)
                .background(colors.surfaceContainerHighest),
        ) {
            if (fraction != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedFraction)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(indicatorColor),
                )
            }
        }
    }
}

@Composable
private fun CacheSection(
    /** 服务端回报过缓存字段时才非空；null 表示「未上报」，不是「命中率 0%」 */
    cache: CacheUsage?,
    outputTokens: Int?,
    reasoningTokens: Int?,
) {
    val colors = MaterialTheme.colorScheme
    val hitPercent = cache?.hitRatePercent(digits = 2)

    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        Text(
            text = stringResource(R.string.chat_message_usage_panel_cache_hit),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = hitPercent ?: stringResource(R.string.chat_message_usage_panel_unreported),
            style = if (hitPercent != null) {
                MaterialTheme.typography.titleLargeEmphasized.copy(fontFeatureSettings = "tnum")
            } else {
                MaterialTheme.typography.bodyMedium
            },
            color = if (hitPercent != null) colors.primary else colors.onSurfaceVariant,
            maxLines = 1,
        )
        // 缓存读取 / 未命中 / 输出紧凑排在同一行，随宽度自动折行，不再各占一行。
        // 缓存未上报时这一行只剩输出/推理，没有就整行不画。
        val hasInlineMetrics = cache != null || outputTokens != null || reasoningTokens != null
        if (hasInlineMetrics) FlowRow(
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
            modifier = Modifier.padding(top = RmSpace.Xs.value),
        ) {
            cache?.let { reported ->
                InlineMetric(
                    label = stringResource(R.string.chat_message_usage_panel_cached_read),
                    value = reported.cachedTokens.formatNumber(),
                )
                InlineMetric(
                    label = stringResource(R.string.chat_message_usage_panel_uncached_input),
                    value = reported.uncachedInputTokens.formatNumber(),
                )
                if (reported.cacheWriteTokens > 0) {
                    InlineMetric(
                        label = stringResource(R.string.chat_message_usage_cache_write),
                        value = reported.cacheWriteTokens.formatNumber(),
                    )
                }
            }
            outputTokens?.let {
                InlineMetric(
                    label = stringResource(R.string.chat_message_usage_output),
                    value = it.formatNumber(),
                )
            }
            reasoningTokens?.let {
                InlineMetric(
                    label = stringResource(R.string.chat_message_usage_panel_reasoning),
                    value = it.formatNumber(),
                )
            }
        }
    }
}

@Composable
private fun InlineMetric(label: String, value: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }
}

@Composable
private fun SpeedAndDuration(data: MessageUsagePanelData) {
    val speed = data.speedTps
    val duration = data.durationMillis
    if (speed == null && duration == null) return

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val fontScale = LocalDensity.current.fontScale
        val axis = PanelAdaptivePolicy.axisForMetrics(
            availableWidthDp = maxWidth.value,
            fontScale = fontScale,
        )
        val items = buildList {
            speed?.let {
                add(
                    Metric(
                        label = stringResource(R.string.chat_message_usage_speed),
                        value = "${it.toFixed(1)} tok/s",
                    )
                )
            }
            duration?.let {
                add(
                    Metric(
                        label = stringResource(R.string.chat_message_usage_duration),
                        value = "${(it / 1000f).toFixed(1)}s",
                    )
                )
            }
        }
        if (axis == PanelAdaptivePolicy.Axis.Horizontal && items.size > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Xl.value)) {
                items.forEach { item ->
                    MetricBlock(item = item, modifier = Modifier.weight(1f))
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                items.forEach { item -> MetricBlock(item = item) }
            }
        }
    }
}

private data class Metric(val label: String, val value: String)

@Composable
private fun MetricBlock(item: Metric, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value),
    ) {
        Text(
            text = item.label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = item.value,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
        )
    }
}

@Composable
private fun TotalsSection(data: MessageUsagePanelData) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        Text(
            text = stringResource(R.string.chat_message_usage_panel_total_section) +
                " · " + stringResource(R.string.chat_message_usage_panel_steps, data.steps),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
        )
        data.totalInputTokens?.let {
            DetailRow(stringResource(R.string.chat_message_usage_total_input), it.formatNumber())
        }
        data.totalCachedTokens?.let {
            DetailRow(stringResource(R.string.chat_message_usage_total_cached), it.formatNumber())
        }
        data.totalOutputTokens?.let {
            DetailRow(stringResource(R.string.chat_message_usage_total_output), it.formatNumber())
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }
}

@Composable
private fun CalculationNotes() {
    val colors = MaterialTheme.colorScheme
    Column(
        verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
        modifier = Modifier.padding(top = RmSpace.Xs.value),
    ) {
        Text(
            text = stringResource(R.string.chat_message_usage_panel_source_title),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
        )
        listOf(
            R.string.chat_message_usage_panel_source_body,
            R.string.chat_message_usage_panel_hit_formula,
            R.string.chat_message_usage_panel_context_note,
        ).forEach { note ->
            Text(
                text = "· " + stringResource(note),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/**
 * 上下文占用的数值：「已用 / 窗口」，窗口未知时只说已用。
 *
 * `maxLines = 2` 而不是 1：320dp + 200% 字号下这一串数字本身就可能超过可用宽度，
 * 允许在 " / " 处折行也好过把「/ 1M」裁掉——分母是判断上下文是否吃紧的关键信息。
 */
@Composable
private fun ContextValueText(context: ContextOccupancy) {
    val used = context.usedTokens.formatNumber()
    val window = context.windowTokens?.formatNumber()
    Text(
        text = if (window != null) {
            "$used / $window"
        } else {
            stringResource(R.string.chat_message_usage_panel_used_only, used)
        },
        style = MaterialTheme.typography.titleMediumEmphasized.copy(fontFeatureSettings = "tnum"),
        maxLines = 2,
    )
}
