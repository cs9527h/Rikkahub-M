package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEachIndexed
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.service.canResumeFailedStep
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalTTSState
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
        // WebView Preview (only show if message has text content)
        val hasTextContent = message.parts.filterIsInstance<UIMessagePart.Text>()
            .any { it.text.isNotBlank() }
        val tts = LocalTTSState.current
        val isTtsAvailable by tts.isAvailable.collectAsStateWithLifecycle()
        val isSpeaking by tts.isSpeaking.collectAsStateWithLifecycle()
        val settings = LocalSettings.current
        val spacing = RmTheme.spacing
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

        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 动作多了以后（平板竖屏、超大字号）整列可能超出屏幕，允许上下滚动
                .verticalScroll(rememberScrollState())
                .padding(spacing.screenPadding.value),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionGap.value),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                actions.fastForEachIndexed { index, actionId ->
                    val spec = checkNotNull(specs[actionId]) {
                        "menu action $actionId has no icon or label"
                    }
                    SegmentedListItem(
                        onClick = {
                            onDismissRequest()
                            spec.onClick()
                        },
                        shapes = ListItemDefaults.segmentedShapes(index = index, count = actions.size),
                        colors = if (actionId.isDestructive) {
                            ListItemDefaults.segmentedColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                leadingContentColor = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        } else if (actionId.requiresConfirmation(message.role)) {
                            // 需要再确认一次的动作提前用次要色调标出来，区别于普通菜单项
                            ListItemDefaults.segmentedColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                leadingContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        } else {
                            ListItemDefaults.segmentedColors()
                        },
                        leadingContent = {
                            Icon(
                                imageVector = spec.icon,
                                contentDescription = null,
                            )
                        },
                    ) {
                        Text(spec.label)
                    }
                }
            }

            // Message Info
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ProvideTextStyle(MaterialTheme.typography.labelSmall) {
                    val metaColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                        alpha = RmTheme.chat.metaTextAlpha,
                    )
                    Text(
                        text = message.createdAt.toJavaLocalDateTime().toLocalString(),
                        color = metaColor,
                    )
                    if (model != null) {
                        Text(text = model.displayName, color = metaColor)
                    }
                }
            }
        }
    }
}
