package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import kotlinx.datetime.toJavaLocalDateTime
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Edit01
import me.rerere.hugeicons.stroke.FavouriteCircle
import me.rerere.hugeicons.stroke.GitFork
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.Refresh03
import me.rerere.hugeicons.stroke.Share04
import me.rerere.hugeicons.stroke.StopCircle
import me.rerere.hugeicons.stroke.TextSelection
import me.rerere.hugeicons.stroke.Translate
import me.rerere.hugeicons.stroke.VolumeHigh
import me.rerere.hugeicons.stroke.WebDesign01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.a11y.AccessibilityPolicy
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.service.canResumeFailedStep
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalTTSState
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.ui.theme.rounded
import me.rerere.rikkahub.utils.copyMessageToClipboard
import me.rerere.rikkahub.utils.extractQuotedContentAsText
import me.rerere.rikkahub.utils.chatTimeLabels
import me.rerere.rikkahub.utils.removeBracketedContent
import me.rerere.rikkahub.utils.toLocalString

@Composable
fun ColumnScope.ChatMessageActionButtons(
    message: UIMessage,
    node: MessageNode,
    onUpdate: (MessageNode) -> Unit,
    /** 已经确认过的重新生成：确认弹窗由 [ChatMessage] 统一持有，两个入口共用 */
    onRegenerate: () -> Unit,
    onOpenActionSheet: () -> Unit,
) {
    val context = LocalContext.current
    val settings = LocalSettings.current
    // RM-013 / 2.3.1：时间戳不再独占一行悬在按钮下方，而是和图标按钮同一行、贴在那一行的外侧端
    val visual = ChatMessageVisualHierarchy.specFor(message.role)
    // 2.3.4：时间改成「有序候选表」，由 UI 按可用宽度从宽到窄挑一条，永不换行。
    val timeLabels = if (settings.displaySetting.showDateTimeInMessage) {
        chatTimeLabels(
            time = message.createdAt.toJavaLocalDateTime(),
            now = LocalDate.now(),
            yesterdayWord = stringResource(R.string.chat_page_yesterday),
            relativeFormat = stringResource(R.string.chat_time_relative_format),
        )
    } else {
        null
    }

    ChatMessageActionRow(
        timeLabels = timeLabels,
        metaTrailsActions = visual.metaTrailsActions,
    ) {
        ChatMessageActionButton(
            icon = HugeIcons.Copy01,
            contentDescription = stringResource(R.string.copy),
            onClick = { context.copyMessageToClipboard(message) },
        )

        ChatMessageActionButton(
            icon = HugeIcons.Refresh03,
            contentDescription = stringResource(R.string.regenerate),
            onClick = onRegenerate,
        )

        ChatMessageActionButton(
            icon = HugeIcons.MoreVertical,
            contentDescription = stringResource(R.string.more_options),
            onClick = onOpenActionSheet,
        )

        ChatMessageBranchSelector(
            node = node,
            onUpdate = onUpdate,
        )
    }
}

/** 时间戳的 testTag：排版回归按它量位置与行数。 */
internal const val MESSAGE_TIME_STAMP_TAG = "message_time_stamp"

/** 操作行的 testTag：2.3.2 的元信息间距回归按它量「正文底 → 操作行顶」。 */
internal const val MESSAGE_ACTION_ROW_TAG = "message_action_row"

/** 时间戳最多占整行的三分之一（权重 0.5 : 1），长日期也不会把图标挤成一列。 */
private const val META_ROW_WEIGHT = 0.5f

/**
 * 消息下方的操作行：图标按钮 + （可选的）时间戳，两者共用同一行。
 *
 * 之前时间戳是按钮下面单独一层：图标行、时间行、下一条消息叠成三层，一条短消息下面悬着一个
 * 孤零零的 `01:25`，既碎又拖高行高。现在时间贴在这一行的外侧端——用户消息在最右、助手消息在最左，
 * 与外层内容对齐边同一条线；左右对称由 [ChatMessageVisualHierarchy] 的规格决定，[Row] 在 RTL
 * 下自动镜像，不需要另写一套坐标。
 *
 * 两段都是 `weight(fill = false)`：时间先按自身宽度量，剩下的才给图标；320dp + 200% 字号时图标会在
 * 自己那段里换行，不会压到时间，也不会把时间挤成 0 宽。
 */
@Composable
internal fun ChatMessageActionRow(
    timeLabels: List<String>?,
    metaTrailsActions: Boolean,
    modifier: Modifier = Modifier,
    actions: @Composable FlowRowScope.() -> Unit,
) {
    val spacing = RmTheme.spacing
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag(MESSAGE_ACTION_ROW_TAG),
        horizontalArrangement = if (metaTrailsActions) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (timeLabels != null && !metaTrailsActions) {
            ChatMessageTimeStamp(
                labels = timeLabels,
                modifier = Modifier.weight(META_ROW_WEIGHT, fill = false),
            )
        }
        FlowRow(
            modifier = Modifier.weight(1f, fill = false),
            horizontalArrangement = Arrangement.spacedBy(spacing.messageActionGap.value),
            itemVerticalAlignment = Alignment.CenterVertically,
            content = actions,
        )
        if (timeLabels != null && metaTrailsActions) {
            ChatMessageTimeStamp(
                labels = timeLabels,
                modifier = Modifier.weight(META_ROW_WEIGHT, fill = false),
            )
        }
    }
}

/**
 * 元信息：labelSmall + onSurfaceVariant，弱化靠字级和颜色，不靠把它推到另一层。
 *
 * 2.3.4：**永远单行**（`maxLines = 1`、`softWrap = false`）。2.3.2 为了照顾 200% 字号下的长日期
 * 给了两行，结果实机上「2026年12月7日 / 14:56:07」把操作行撑成两行高，三个 48dp 图标上下不齐。
 * 现在宽度不够时不是换行，而是按 [labels] 的顺序降级：跨年日期 → 同年月日 → 只留 `HH:mm`。
 */
@Composable
private fun ChatMessageTimeStamp(
    labels: List<String>,
    modifier: Modifier = Modifier,
) {
    val spacing = RmTheme.spacing
    val style = MaterialTheme.typography.labelSmall
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier.padding(horizontal = spacing.messageActionRowPadding.value),
    ) {
        // 只在宽度/字号/候选表变化时重算，避免每帧测量
        val text = remember(labels, constraints.maxWidth, style, density) {
            pickTimeLabel(labels, constraints.maxWidth, measurer, style, density)
        }
        Text(
            text = text,
            style = style,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = RmTheme.chat.metaTextAlpha),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            modifier = Modifier.testTag(MESSAGE_TIME_STAMP_TAG),
        )
    }
}

/** 按可用宽度从宽到窄挑一条；全都放不下时退回最后一条（只有时间，`HH:mm` 必然放得下）。 */
private fun pickTimeLabel(
    labels: List<String>,
    maxWidthPx: Int,
    measurer: TextMeasurer,
    style: TextStyle,
    density: Density,
): String {
    if (maxWidthPx == Int.MAX_VALUE || maxWidthPx <= 0) return labels.last()
    return labels.firstOrNull { candidate ->
        measurer.measure(
            text = candidate,
            style = style,
            maxLines = 1,
            softWrap = false,
            density = density,
        ).size.width <= maxWidthPx
    } ?: labels.last()
}

// 消息下方的小号图标按钮，按下时圆形收成方角
@Composable
internal fun ChatMessageActionButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    // 2.3.2：命中框给足 48dp（此前 40dp 不达标），图标仍是 18dp，
    // 框内 15dp 的对称内缩就是元信息区的视觉留白，不再另加 padding 撑开。
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        IconButton(
            onClick = onClick,
            shapes = IconButtonDefaults.shapes(),
            modifier = modifier.size(AccessibilityPolicy.MIN_TOUCH_TARGET_DP.dp),
            enabled = enabled,
            colors = IconButtonDefaults.iconButtonColors(
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(RmTheme.sizes.iconMedium.dp),
            )
        }
    }
}


/** 菜单项渲染所需的图标、文案和点击回调；顺序与分组由 [messageMenuActions] 决定 */
private class MessageActionSpec(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
)

/**
 * 消息操作菜单（RM-014）。长按消息和点「更多」都进这里，动作列表来自 [messageMenuActions]，
 * 两个入口不会出现两套顺序或漏项。
 *
 * 布局按「高频宫格 + 紧凑列表 + 独立删除」三段：
 * - 顶部宫格放复制全部 / 选择复制 / 引用 / 编辑，四列在手机上刚好一行，大字号自动降为两列；
 * - 其余动作是 48dp 的单行列表，不再每项套一张大卡片；
 * - 删除落在最底部一条，只有图标和文字用警示色，不再铺一整块错误色背景。
 *
 * 面板高度按内容决定，最多占可用高度的 [RmListTokens.menuMaxHeightFraction]，
 * 超出后内部滚动：动作再多也不会把菜单撑成整屏。
 */
@Composable
fun ChatMessageActionsSheet(
    message: UIMessage,
    model: Model?,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
    onQuote: (() -> Unit)? = null,
    onShare: () -> Unit,
    onFork: () -> Unit,
    onSelectAndCopy: () -> Unit,
    onRegenerate: (() -> Unit)? = null,
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onWebViewPreview: () -> Unit,
    onRequestTranslate: (() -> Unit)? = null,
    onRetryStep: (() -> Unit)? = null,
    onDismissRequest: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        // WebView Preview (only show if message has text content)
        val hasTextContent = message.parts.filterIsInstance<UIMessagePart.Text>()
            .any { it.text.isNotBlank() }
        val tts = LocalTTSState.current
        val isTtsAvailable by tts.isAvailable.collectAsStateWithLifecycle()
        val isSpeaking by tts.isSpeaking.collectAsStateWithLifecycle()
        val settings = LocalSettings.current
        val canRetryStep = onRetryStep != null && message.canResumeFailedStep()

        val actions = messageMenuActions(
            MessageMenuAvailability(
                isAssistantMessage = message.role == MessageRole.ASSISTANT,
                hasTextContent = hasTextContent,
                ttsAvailable = isTtsAvailable,
                canTranslate = onRequestTranslate != null,
                canQuote = onQuote != null,
                canToggleFavorite = onToggleFavorite != null,
                canRetryStep = canRetryStep,
                canRegenerate = onRegenerate != null,
            )
        )
        val plan = planMessageMenu(actions)

        // 菜单只描述「能做什么」，每一项的图标文案在这里补齐；动作顺序不在这里决定
        val specs = buildMap {
            put(
                MessageActionId.CopyText,
                MessageActionSpec(HugeIcons.Copy01, stringResource(R.string.copy_all), onCopy),
            )
            put(
                MessageActionId.SelectAndCopy,
                MessageActionSpec(HugeIcons.TextSelection, stringResource(R.string.select_and_copy), onSelectAndCopy),
            )
            if (onQuote != null) {
                put(
                    MessageActionId.Quote,
                    MessageActionSpec(HugeIcons.MessageAdd01, stringResource(R.string.chat_message_quote), onQuote),
                )
            }
            put(
                MessageActionId.Edit,
                MessageActionSpec(HugeIcons.Edit01, stringResource(R.string.edit), onEdit),
            )
            if (onRegenerate != null) {
                put(
                    MessageActionId.Regenerate,
                    MessageActionSpec(HugeIcons.Refresh03, stringResource(R.string.regenerate), onRegenerate),
                )
            }
            put(
                MessageActionId.Share,
                MessageActionSpec(HugeIcons.Share04, stringResource(R.string.share), onShare),
            )
            put(
                MessageActionId.Fork,
                MessageActionSpec(HugeIcons.GitFork, stringResource(R.string.create_fork), onFork),
            )
            if (onToggleFavorite != null) {
                put(
                    MessageActionId.Favorite,
                    MessageActionSpec(
                        HugeIcons.FavouriteCircle,
                        stringResource(
                            if (isFavorite) R.string.chat_message_remove_favorite
                            else R.string.chat_message_add_favorite
                        ),
                        onToggleFavorite,
                    ),
                )
            }
            if (isTtsAvailable) {
                put(
                    MessageActionId.Speak,
                    MessageActionSpec(
                        if (isSpeaking) HugeIcons.StopCircle else HugeIcons.VolumeHigh,
                        stringResource(if (isSpeaking) R.string.stop else R.string.tts),
                        onClick = {
                            if (isSpeaking) {
                                tts.stop()
                            } else {
                                val text = message.toText()
                                var spokenText = text
                                if (settings.displaySetting.ttsOnlyReadQuoted) {
                                    spokenText = spokenText.extractQuotedContentAsText() ?: spokenText
                                }
                                if (settings.displaySetting.ttsOnlyReadOutsideBrackets) {
                                    spokenText = spokenText.removeBracketedContent() ?: spokenText
                                }
                                tts.speak(spokenText)
                            }
                        },
                    ),
                )
            }
            if (onRequestTranslate != null) {
                put(
                    MessageActionId.Translate,
                    MessageActionSpec(HugeIcons.Translate, stringResource(R.string.translate), onRequestTranslate),
                )
            }
            if (canRetryStep) {
                put(
                    MessageActionId.RetryStep,
                    MessageActionSpec(
                        HugeIcons.Refresh03,
                        stringResource(R.string.chat_message_retry_step),
                        checkNotNull(onRetryStep),
                    ),
                )
            }
            if (hasTextContent) {
                put(
                    MessageActionId.WebPreview,
                    MessageActionSpec(
                        HugeIcons.WebDesign01,
                        stringResource(R.string.render_with_webview),
                        onWebViewPreview,
                    ),
                )
            }
            put(
                MessageActionId.Delete,
                MessageActionSpec(HugeIcons.Delete01, stringResource(R.string.delete), onDelete),
            )
        }

        val runAction: (MessageActionId) -> Unit = { actionId ->
            onDismissRequest()
            checkNotNull(specs[actionId]) { "menu action $actionId has no icon or label" }.onClick()
        }

        val listTokens = RmTheme.list
        val spacing = RmTheme.spacing
        val maxHeight = LocalConfiguration.current.screenHeightDp.dp * listTokens.menuMaxHeightFraction

        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 平板横屏时面板不拉满整宽，保持单列可读行宽
                .widthIn(max = listTokens.panelMaxWidth.dp)
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = listTokens.panelHorizontalPadding.dp)
                .padding(bottom = RmSpace.Lg.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
        ) {
            // 元信息放在最上面一行小字：它是「参考」，不和操作抢视觉带
            MessageMenuMeta(message = message, model = model)

            QuickActionGrid(
                actions = plan.quickActions,
                specs = specs,
                onAction = runAction,
            )

            if (plan.moreActions.isNotEmpty()) {
                Column {
                    plan.moreActions.forEach { actionId ->
                        CompactActionRow(
                            spec = checkNotNull(specs[actionId]),
                            onClick = { runAction(actionId) },
                        )
                    }
                }
            }

            if (plan.destructive.isNotEmpty()) {
                Spacer(modifier = Modifier.height(RmSpace.Xs.value))
                plan.destructive.forEach { actionId ->
                    DestructiveActionRow(
                        spec = checkNotNull(specs[actionId]),
                        onClick = { runAction(actionId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageMenuMeta(message: UIMessage, model: Model?) {
    val metaColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(
        alpha = RmTheme.chat.metaTextAlpha,
    )
    val text = buildList {
        add(message.createdAt.toJavaLocalDateTime().toLocalString())
        model?.displayName?.takeIf { it.isNotBlank() }?.let(::add)
    }.joinToString(" · ")
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = metaColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * 高频动作宫格：固定最多三列，完整能力下正好 2×3。
 *
 * 不按宽度算列数：360dp 下曾被算成 4 列，第一行三个、第二行只剩「编辑」，
 * 视觉上明显不对称。现在按动作数量做均衡分行（4 项→2+2，5 项→3+2，6 项→3+3），
 * 每种消息类型缺项时也不会出现空洞或单个孤立图标。
 */
@Composable
private fun QuickActionGrid(
    actions: List<MessageActionId>,
    specs: Map<MessageActionId, MessageActionSpec>,
    onAction: (MessageActionId) -> Unit,
) {
    if (actions.isEmpty()) return
    val listTokens = RmTheme.list
    val rows = balancedRows(actions, maxColumns = 3)
    Column(verticalArrangement = Arrangement.spacedBy(listTokens.quickActionGap.dp)) {
        rows.forEach { rowActions ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(listTokens.quickActionGap.dp),
            ) {
                rowActions.forEach { actionId ->
                    QuickActionTile(
                        spec = checkNotNull(specs[actionId]),
                        onClick = { onAction(actionId) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** 把动作按最多 [maxColumns] 列尽量均分到若干行，行数取最少。 */
internal fun balancedRows(
    actions: List<MessageActionId>,
    maxColumns: Int,
): List<List<MessageActionId>> {
    if (actions.isEmpty() || maxColumns <= 0) return emptyList()
    val rowCount = (actions.size + maxColumns - 1) / maxColumns
    val base = actions.size / rowCount
    val extra = actions.size % rowCount
    var index = 0
    return List(rowCount) { row ->
        val size = base + if (row < extra) 1 else 0
        actions.subList(index, index + size).also { index += size }
    }
}

@Composable
private fun QuickActionTile(
    spec: MessageActionSpec,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listTokens = RmTheme.list
    Column(
        modifier = modifier
            .heightIn(min = listTokens.quickActionMinSize.dp)
            .clip(RmTheme.shapes.rounded(RmTheme.shapes.md))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = RmSpace.Sm.value, horizontal = RmSpace.Xs.value),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
    ) {
        Box(
            modifier = Modifier
                .size(listTokens.quickActionMinSize.dp / 2)
                .background(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = spec.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(RmTheme.sizes.iconLarge.dp),
            )
        }
        Text(
            text = spec.label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** 紧凑列表行：48dp 高、整行可点，不套卡片、不加分割线。 */
@Composable
private fun CompactActionRow(
    spec: MessageActionSpec,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = RmTheme.list.rowCompact.dp)
            .clip(RmTheme.shapes.rounded(RmTheme.shapes.sm))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = RmSpace.Md.value),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
    ) {
        Icon(
            imageVector = spec.icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(RmTheme.sizes.iconMedium.dp),
        )
        Text(
            text = spec.label,
            style = MaterialTheme.typography.bodyLarge,
            // 和标题同一套规则：150% 字号起放宽到 2 行。菜单行是「图标 + 标签」，
            // 320dp/200% 下标签可用宽度只剩约 226dp，"Render with WebView" 这类
            // 十来个字符的标签一行放不下，maxLines = 1 会被省略号吃掉。
            maxLines = AccessibilityPolicy.titleMaxLines(LocalDensity.current.fontScale),
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 危险动作：只把图标和文字标成错误色，不加整块背景。 */
@Composable
private fun DestructiveActionRow(
    spec: MessageActionSpec,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = RmTheme.list.rowCompact.dp)
            .clip(RmTheme.shapes.rounded(RmTheme.shapes.sm))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = RmSpace.Md.value),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
    ) {
        Icon(
            imageVector = spec.icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(RmTheme.sizes.iconMedium.dp),
        )
        Text(
            text = spec.label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
            // 与普通行同样的行数规则；顺带补上显式 Ellipsis，默认 Clip 会把字裁一半
            maxLines = AccessibilityPolicy.titleMaxLines(LocalDensity.current.fontScale),
            overflow = TextOverflow.Ellipsis,
        )
    }
}
