package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.datetime.toJavaLocalDateTime
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.TokenUsageSource
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.resolveUsageSource
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Layers01
import me.rerere.hugeicons.stroke.Repeat
import me.rerere.hugeicons.stroke.Zap
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.a11y.AccessibilityPolicy
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.utils.formatNumber
import me.rerere.rikkahub.utils.toFixed
import java.time.Duration

/**
 * 显示消息的技术统计信息（如 token 使用量），点击打开完整的用量面板。
 *
 * 多轮工具调用时 usage 是已回报步骤的累计值，行内只显示最近一次有回报的上下文占用。
 * 行内只保留三个能一眼扫过的数字（步数 / 速度 / 上下文），命中率、缓存明细、口径说明
 * 都在 [MessageUsageSheet] 里——行内塞不下，也不该让正文旁边常驻一坨说明文字。
 *
 * Provider 一次都没回报 usage 时，行内改显示本地估算并带 ≈ 标记（见
 * [me.rerere.ai.ui.resolveUsageSource]）；估算不出来才说未上报，两者不会混在一起。
 */
/** 用量行的 testTag：2.3.2 的元信息间距回归按它量「操作行底 → 用量行顶」。 */
internal const val MESSAGE_USAGE_LINE_TAG = "message_usage_line"

/**
 * 用量行的命中框（2.3.2）：宽 48dp、高 40dp、内容顶对齐。
 *
 * 以前是 48×48 且内容居中，16dp 的小字上下各多出 16dp 空白：操作行下面那一段看起来
 * 就比正文下面那一段空一截。改成 40dp + 顶对齐后，上沿不再产生额外空白，
 * 两段结构间距由 [ChatMessageVisualSpec.metaGap] 一处决定。
 */
@Composable
private fun MessageUsageLineShell(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier.messageUsageTouchTarget(),
        contentAlignment = Alignment.TopStart,
    ) {
        content()
    }
}

private fun Modifier.messageUsageTouchTarget(): Modifier = sizeIn(
    minWidth = AccessibilityPolicy.MIN_TOUCH_TARGET_DP.dp,
    minHeight = META_USAGE_TARGET_DP.dp,
)

@Composable
fun ChatMessageNerdLine(
    message: UIMessage,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        MessageUsageLineShell(modifier = modifier) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = color,
            )
        }
        return
    }

    // 消息里的模型快照不带上下文窗口，只能从设置里按 ID 找；模型被删了就不显示窗口大小
    val contextLength = remember(settings.providers, message.modelId) {
        settings.findModelById(message.modelId)?.contextLength?.takeIf { it > 0 }
    }
    val panelData = remember(usage, contextLength, message) {
        buildMessageUsagePanelData(
            lastUsage = usage.lastReportedContext,
            total = usage.total,
            steps = message.stepCount ?: 1,
            durationMillis = message.usageDurationMillis(),
            contextWindow = contextLength,
        )
    }
    var showUsageSheet by rememberSaveable(message.id) { mutableStateOf(false) }
    val panelTitle = stringResource(R.string.chat_message_usage_panel_title)
    // 面板数据只有输出 Token、没有步数/速度/上下文时，行内一个子项都不渲染；
    // 这时保持 48dp 可点会得到一个「点开是空面板」的隐形热区，直接不可点。
    val hasVisibleStats = panelData != null &&
        (panelData.steps > 1 || panelData.speedTps != null || panelData.context != null)

    ProvideTextStyle(MaterialTheme.typography.labelSmall.copy(color = color)) {
        CompositionLocalProvider(LocalContentColor provides color) {
            // 文字只有 16sp 高，但这是打开面板的唯一入口：命中区仍然给足（宽 48dp、高 40dp），
            // 但内容顶对齐——多出来的空白全部落在文字下方，不会在「操作行 → 用量行」之间
            // 再撑出 16dp 的额外空隙（2.3.2 的实机反馈）。
            Box(
                modifier = modifier
                    .messageUsageTouchTarget()
                    .clip(RoundedCornerShape(RmTheme.shapes.sm.dp))
                    .clickable(enabled = hasVisibleStats, role = Role.Button) { showUsageSheet = true }
                    .semantics { contentDescription = panelTitle }
                    .padding(horizontal = RmSpace.Xs.value)
                    .testTag(MESSAGE_USAGE_LINE_TAG),
                contentAlignment = Alignment.TopStart,
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Tight.value),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (panelData != null) {
                        if (panelData.steps > 1) {
                            StatsItem(
                                icon = {
                                    StatsIcon(
                                        HugeIcons.Repeat,
                                        stringResource(R.string.chat_message_usage_step_count),
                                    )
                                },
                                content = {
                                    Text(text = stringResource(R.string.chat_message_usage_steps, panelData.steps))
                                },
                            )
                        }
                        panelData.speedTps?.let { tps ->
                            StatsItem(
                                icon = { StatsIcon(HugeIcons.Zap, stringResource(R.string.chat_message_usage_speed)) },
                                content = { Text(text = "${tps.toFixed(1)} tok/s") },
                            )
                        }
                        panelData.context?.let { context ->
                            StatsItem(
                                icon = {
                                    StatsIcon(
                                        HugeIcons.Layers01,
                                        stringResource(R.string.chat_message_usage_context),
                                    )
                                },
                                content = {
                                    // 行内沿用 `%1$s ctx` 这种窄标签：320dp + 200% 字号下比
                                    // 「144.1K 上下文」省一大截宽度，也是 ChatMessageUsageProvenanceTest
                                    // 断言的文案（改成整词会让那条用例静默失效）
                                    Text(
                                        text = stringResource(
                                            R.string.chat_message_usage_context_short,
                                            context.usedTokens.formatNumber(),
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showUsageSheet && hasVisibleStats && panelData != null) {
        MessageUsageSheet(
            data = panelData,
            onDismissRequest = { showUsageSheet = false },
        )
    }
}

@Composable
private fun StatsIcon(imageVector: ImageVector, contentDescription: String) {
    Icon(
        imageVector = imageVector,
        contentDescription = contentDescription,
        modifier = Modifier.size(RmTheme.sizes.iconSmall.dp),
    )
}

@Composable
fun StatsItem(
    icon: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RmSpace.None.value),
    ) {
        icon()
        content()
    }
}

// 旧消息没有记录生成耗时时可以显示可计算的经过时间，不据此推算 Token 数。
private fun UIMessage.usageDurationMillis(): Long? = finishedAt?.let { finishedAt ->
    generationTimeMs ?: Duration.between(
        createdAt.toJavaLocalDateTime(),
        finishedAt.toJavaLocalDateTime()
    ).toMillis()
}?.takeIf { it > 0 }
