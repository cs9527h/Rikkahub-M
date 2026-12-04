package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.datetime.toJavaLocalDateTime
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowRight01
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
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.service.canResumeFailedStep
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalTTSState
import me.rerere.rikkahub.ui.a11y.minimumTouchTarget
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.utils.copyMessageToClipboard
import me.rerere.rikkahub.utils.extractQuotedContentAsText
import me.rerere.rikkahub.utils.removeBracketedContent
import me.rerere.rikkahub.utils.toLocalString
import me.rerere.rikkahub.utils.toMessageTimeString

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
    val spacing = RmTheme.spacing

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(spacing.messageActionGap.value),
        itemVerticalAlignment = Alignment.CenterVertically,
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

    if (settings.displaySetting.showDateTimeInMessage) {
        // RM-013：时间戳单独一层（[ChatMessageLayer.Meta]）——不再和图标按钮挤同一条 FlowRow：
        // 一是层级：操作是「可做」，时间是「参考」，放在按钮行里两者抢同一视觉带；
        // 二是稳定：有没有时间戳都会让右侧操作区宽度跳变。
        // 弱化方式仍然是 labelSmall + onSurfaceVariant，不靠把正文压暗（对比度由 RmMetadataContrastTest 守着）。
        Text(
            text = message.createdAt.toJavaLocalDateTime().toMessageTimeString(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                alpha = RmTheme.chat.metaTextAlpha,
            ),
            maxLines = 1,
            modifier = Modifier.padding(horizontal = spacing.messageActionRowPadding.value),
        )
    }
}

private val ActionIconSize = 18.dp

// 消息下方的小号图标按钮，按下时圆形收成方角
@Composable
internal fun ChatMessageActionButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    // 按钮排得密，不让 48dp 的最小触控尺寸把间距撑开
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        IconButton(
            onClick = onClick,
            shapes = IconButtonDefaults.shapes(),
            modifier = modifier.size(IconButtonDefaults.extraSmallContainerSize()),
            enabled = enabled,
            colors = IconButtonDefaults.iconButtonColors(
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(ActionIconSize),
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
 * 消息操作菜单。长按消息和点「更多」都进这里，动作列表来自 [messageMenuActions]，
 * 两个入口不会出现两套顺序或漏项。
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
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        ChatMessageActionsContent(
            message = message,
            model = model,
            onCopy = onCopy,
            onDelete = onDelete,
            onEdit = onEdit,
            onQuote = onQuote,
            onShare = onShare,
            onFork = onFork,
            onSelectAndCopy = onSelectAndCopy,
            onRegenerate = onRegenerate,
            isFavorite = isFavorite,
            onToggleFavorite = onToggleFavorite,
            onWebViewPreview = onWebViewPreview,
            onRequestTranslate = onRequestTranslate,
            onRetryStep = onRetryStep,
            onDismissRequest = onDismissRequest,
        )
    }
}

/**
 * 菜单正文。
 *
 * 从 [ChatMessageActionsSheet] 里抽出来，是为了能在不用弹窗的情况下按「320dp 窄屏 +
 * 200% 字号」直接渲染断言（见 `ChatMessageMenuTest`）：`ModalBottomSheet` 的宽度由窗口决定，
 * 在测试里只能拿到模拟器自己的宽度，窄屏适配就无从验证。
 */
@Composable
fun ChatMessageActionsContent(
    message: UIMessage,
    model: Model?,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onFork: () -> Unit,
    onSelectAndCopy: () -> Unit,
    onWebViewPreview: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    onQuote: (() -> Unit)? = null,
    onRegenerate: (() -> Unit)? = null,
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onRequestTranslate: (() -> Unit)? = null,
    onRetryStep: (() -> Unit)? = null,
) {
    // WebView Preview (only show if message has text content)
    val hasTextContent = message.parts.filterIsInstance<UIMessagePart.Text>()
        .any { it.text.isNotBlank() }
    val tts = LocalTTSState.current
    val isTtsAvailable by tts.isAvailable.collectAsStateWithLifecycle()
    val isSpeaking by tts.isSpeaking.collectAsStateWithLifecycle()
    val settings = LocalSettings.current
    val spacing = RmTheme.spacing
    val canRetryStep = onRetryStep != null && message.canResumeFailedStep()

    val availability = MessageMenuAvailability(
        isAssistantMessage = message.role == MessageRole.ASSISTANT,
        hasTextContent = hasTextContent,
        ttsAvailable = isTtsAvailable,
        canTranslate = onRequestTranslate != null,
        canQuote = onQuote != null,
        canToggleFavorite = onToggleFavorite != null,
        canRetryStep = canRetryStep,
        canRegenerate = onRegenerate != null,
    )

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

    // 用户反馈「消息操作菜单占满屏幕」：动作数量没变，但不再一律铺开。
    // 主操作一行直接可见，其余动作默认折起，删除单独一行——菜单从「满屏一列」收成 3 段。
    var overflowExpanded by rememberSaveable { mutableStateOf(false) }
    val layout = messageMenuLayout(availability)

    Column(
        modifier = modifier
            .fillMaxWidth()
            // 大字号 + 展开「更多」后整列可能超出屏幕，允许上下滚动
            .verticalScroll(rememberScrollState())
            .padding(spacing.screenPadding.value),
        verticalArrangement = Arrangement.spacedBy(spacing.inlineGap.value),
    ) {
        // 主操作：紧凑动作行。
        //
        // FlowRow 只在「放得下」时用：FlowRow 会给同一行后续子项按剩余宽度约束，
        // 320dp + 200% 字号下第二个动作只剩百来 dp，标签就被省略号吃掉
        // （CI 用例 menuOffersFrequentActionsBeforeDangerousOnes 抓到的就是这个）。
        // 窄屏或大字号时改成整宽纵向排列：动作数量不变，标签永远能排满一行或折两行。
        val fontScale = LocalDensity.current.fontScale
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val stacked = shouldStackPrimaryActions(
                fontScale = fontScale,
                availableWidthDp = maxWidth.value,
                actionCount = layout.primary.size,
            )
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.inlineGap.value)) {
                    layout.primary.fastForEach { actionId ->
                        val spec = checkNotNull(specs[actionId])
                        CompactActionButton(
                            spec = spec,
                            fillWidth = true,
                            onClick = {
                                onDismissRequest()
                                spec.onClick()
                            },
                        )
                    }
                }
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(spacing.inlineGap.value),
                    verticalArrangement = Arrangement.spacedBy(spacing.inlineGap.value),
                ) {
                    layout.primary.fastForEach { actionId ->
                        val spec = checkNotNull(specs[actionId])
                        CompactActionButton(
                            spec = spec,
                            onClick = {
                                onDismissRequest()
                                spec.onClick()
                            },
                        )
                    }
                }
            }
        }

        // 折叠段：默认收起，展开后仍然是同一份动作列表，只是不占常驻高度
        if (layout.overflow.isNotEmpty()) {
            TextButton(
                onClick = { overflowExpanded = !overflowExpanded },
                modifier = Modifier.minimumTouchTarget(),
            ) {
                Icon(
                    imageVector = if (overflowExpanded) HugeIcons.ArrowDown01 else HugeIcons.ArrowRight01,
                    contentDescription = null,
                    modifier = Modifier.size(RmTheme.sizes.icon.dp),
                )
                Spacer(Modifier.width(spacing.inlineGap.value))
                Text(
                    text = stringResource(R.string.more_options),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            if (overflowExpanded) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    layout.overflow.fastForEachIndexed { index, actionId ->
                        val spec = checkNotNull(specs[actionId])
                        MenuRow(
                            spec = spec,
                            index = index,
                            count = layout.overflow.size,
                            role = message.role,
                            actionId = actionId,
                            onDismissRequest = onDismissRequest,
                        )
                    }
                }
            }
        }

        // 危险动作单独一行：删除不和普通动作共用同一组圆角，也不跟着「更多」一起折起
        layout.danger.fastForEach { actionId ->
            val spec = checkNotNull(specs[actionId])
            MenuRow(
                spec = spec,
                index = 0,
                count = 1,
                role = message.role,
                actionId = actionId,
                onDismissRequest = onDismissRequest,
            )
        }

        // 元信息压成一行：之前时间是两行居中文本，短，但把菜单再拉高一截
        ProvideTextStyle(MaterialTheme.typography.labelSmall) {
            val metaColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                alpha = RmTheme.chat.metaTextAlpha,
            )
            val meta = listOfNotNull(
                message.createdAt.toJavaLocalDateTime().toLocalString(),
                model?.displayName?.takeIf { it.isNotBlank() },
            )
            Text(
                text = meta.joinToString(" · "),
                color = metaColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * 主操作行里的紧凑动作：图标 + 短标签，一整块都是一个点击区。
 *
 * 不用 `FilledTonalButton` 这类高强调度组件——菜单里 3~4 个按钮全部强调，就等于没有强调。
 * 中性 container 色 + 圆角，和 [SegmentedListItem] 的视觉重量拉开一档。
 */
@Composable
private fun CompactActionButton(
    spec: MessageActionSpec,
    fillWidth: Boolean = false,
    onClick: () -> Unit,
) {
    val spacing = RmTheme.spacing
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(RmTheme.shapes.md.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .minimumTouchTarget(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.messageActionGap.value),
            modifier = Modifier.padding(
                horizontal = spacing.inlineGap.value,
                vertical = spacing.messageActionRowPadding.value,
            ),
        ) {
            Icon(
                imageVector = spec.icon,
                contentDescription = null,
                modifier = Modifier.size(RmTheme.sizes.iconMedium.dp),
            )
            Text(
                text = spec.label,
                style = MaterialTheme.typography.labelLarge,
                // 320dp + 200% 字号下标签宁可折行，也不要出现省略号：菜单项被截成
                // 「全部复…」等于让用户猜。竖排整宽时行数不设上限（整列本来就可滚动），
                // 只要没有超长不可断词就永远不会走到省略号分支。
                maxLines = if (fillWidth) Int.MAX_VALUE else 2,
                // 竖排整宽时用 Visible：动作名一个字都不能丢（无障碍下用户要靠它认按钮），
                // 紧凑横排仍用 Ellipsis 保持行高整齐。
                overflow = if (fillWidth) TextOverflow.Visible else TextOverflow.Ellipsis,
            )
        }
    }
}

/** 折叠段和危险段的菜单项：仍然是 [SegmentedListItem]，颜色只用来表达「会再确认」「会删掉」 */
@Composable
private fun MenuRow(
    spec: MessageActionSpec,
    index: Int,
    count: Int,
    role: MessageRole,
    actionId: MessageActionId,
    onDismissRequest: () -> Unit,
) {
    SegmentedListItem(
        onClick = {
            onDismissRequest()
            spec.onClick()
        },
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        colors = when {
            actionId.isDestructive -> ListItemDefaults.segmentedColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                leadingContentColor = MaterialTheme.colorScheme.onErrorContainer,
            )

            actionId.requiresConfirmation(role) -> ListItemDefaults.segmentedColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                leadingContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )

            else -> ListItemDefaults.segmentedColors()
        },
        leadingContent = {
            Icon(imageVector = spec.icon, contentDescription = null)
        },
    ) {
        Text(spec.label)
    }
}
