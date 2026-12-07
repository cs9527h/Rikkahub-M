package me.rerere.rikkahub.ui.components.message

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.ui.toast.ToastType
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAll
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessageAnnotation
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.isEmptyUIMessage
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.MusicNote03
import me.rerere.hugeicons.stroke.Video01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.AssistantAffectScope
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.data.model.replaceRegexes
import me.rerere.rikkahub.ui.components.richtext.MarkdownBlock
import me.rerere.rikkahub.ui.components.richtext.SelectableContent
import me.rerere.rikkahub.ui.components.richtext.ZoomableAsyncImage
import me.rerere.rikkahub.ui.components.richtext.buildMarkdownPreviewHtml
import me.rerere.rikkahub.ui.components.ui.ChainOfThought
import me.rerere.rikkahub.ui.components.ui.Favicon
import me.rerere.rikkahub.ui.components.ui.FaviconRow
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.modifier.shimmer
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalWorkspaceId
import me.rerere.rikkahub.ui.theme.LocalChatFontFamily
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.ui.theme.bubbleShape
import me.rerere.rikkahub.ui.theme.rememberChatFontFamily
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.utils.copyMessageToClipboard
import me.rerere.rikkahub.utils.openUrl
import me.rerere.rikkahub.utils.urlDecode
import me.rerere.ui.charts.ChartCard
import me.rerere.ui.charts.ChartSpec
import me.rerere.ui.components.RikkaConfirmDialog
import me.rerere.ui.webview.WebViewContentCache
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import kotlin.uuid.Uuid

@Composable
fun ChatMessage(
    node: MessageNode,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    model: Model? = null,
    assistant: Assistant? = null,
    lastMessage: Boolean = false,
    onFork: () -> Unit,
    onRegenerate: () -> Unit,
    onEdit: () -> Unit,
    /** 失败后从断点继续，复用已执行完的工具结果；为 null 时不显示入口 */
    onRetryStep: (() -> Unit)? = null,
    onQuote: (String) -> Unit = {},
    onShare: () -> Unit,
    onDelete: (UIMessage) -> Unit,
    onUpdate: (MessageNode) -> Unit,
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onTranslate: ((UIMessage, Locale) -> Unit)? = null,
    onClearTranslation: (UIMessage) -> Unit = {},
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String) -> Unit)? = null,
    onToolAnswer: ((toolCallId: String, answer: String) -> Unit)? = null,
) {
    val previewScope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    var preparingPreview by remember { mutableStateOf(false) }
    val message = node.messages[node.selectIndex]
    // Every message surface requests confirmation here, including those that return early.
    var showDeleteConfirm by remember(message.id) { mutableStateOf(false) }
    val currentMessageId by rememberUpdatedState(message.id)
    val requestDelete: () -> Unit = {
        if (currentMessageId == message.id) showDeleteConfirm = true
    }
    // 重新生成在用户消息上会丢掉后面的对话，和删除一样先问一次；助手消息只多一个分支，不打扰
    var showRegenerateConfirm by remember(message.id) { mutableStateOf(false) }
    val requestRegenerate: () -> Unit = {
        if (MessageActionId.Regenerate.requiresConfirmation(message.role)) {
            showRegenerateConfirm = true
        } else {
            onRegenerate()
        }
    }
    if (showDeleteConfirm) {
        RikkaConfirmDialog(
            show = true,
            title = stringResource(R.string.delete),
            confirmText = stringResource(R.string.confirm),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                if (showDeleteConfirm && currentMessageId == message.id) {
                    showDeleteConfirm = false
                    onDelete(message)
                }
            },
            onDismiss = { showDeleteConfirm = false },
            text = {
                val warning = if (message.isContextCheckpoint) {
                    R.string.chat_page_delete_checkpoint_message
                } else {
                    R.string.chat_page_delete_message_confirm
                }
                Text(stringResource(warning))
            },
        )
    }
    if (showRegenerateConfirm) {
        RikkaConfirmDialog(
            show = true,
            title = stringResource(R.string.regenerate),
            confirmText = stringResource(R.string.confirm),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                if (showRegenerateConfirm && currentMessageId == message.id) {
                    showRegenerateConfirm = false
                    onRegenerate()
                }
            },
            onDismiss = { showRegenerateConfirm = false },
            text = { Text(stringResource(R.string.regenerate_confirm_message)) },
        )
    }

    if (message.isContextCheckpoint) {
        ChatMessageContextCheckpoint(
            message = message,
            onEdit = onEdit,
            onDelete = requestDelete,
            modifier = modifier,
        )
        return
    }
    // 助手消息在第一个 token 之前也可能只有 Notice，那时要走下面的流程才有加载状态和操作栏
    if (message.role == MessageRole.USER && message.isNoticeOnly) {
        ChatMessageNotices(
            message = message,
            // 回复失败时这是最后一个节点，没有助手消息可以点重新生成
            // 失败重试等于重新生成这条用户消息，同样要过一次确认
            onRetry = requestRegenerate.takeIf { lastMessage && !loading },
            onDelete = requestDelete,
            modifier = modifier,
        )
        return
    }
    val settings = LocalSettings.current.displaySetting
    val chatFontFamily = LocalChatFontFamily.current ?: rememberChatFontFamily(settings)
    // 与上游一致：按当前 LocalTextStyle 的字号/行高缩放，用户字号比例仍然生效。
    val textStyle = LocalTextStyle.current.copy(
        fontSize = LocalTextStyle.current.fontSize * settings.fontSizeRatio,
        lineHeight = LocalTextStyle.current.lineHeight * settings.fontSizeRatio,
        fontFamily = chatFontFamily
    )
    var showActionsSheet by remember { mutableStateOf(false) }
    // 长按消息正文时记住被按下的那一段，菜单里的「引用」用它而不是整条消息
    var longPressQuote by remember(message.id) { mutableStateOf<String?>(null) }
    var showTranslateDialog by remember { mutableStateOf(false) }
    var showSelectCopySheet by remember { mutableStateOf(false) }
    // 删除在更多菜单里，离开菜单后仍要一次确认：消息删掉就找不回来，误触代价太高
    val navController = LocalNavController.current
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val spacing = RmTheme.spacing
    // RM-013：对齐与缩进由 ChatMessageVisualHierarchy 统一给出，内容 / 操作 / 元信息共用一条对齐边
    val visual = ChatMessageVisualHierarchy.specFor(message.role, RmTheme.chat)
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = visual.horizontalAlignment,
        // 2.3.2：间距全部显式给出，让元信息块的顶边能取到 0（与块内那一段同值）
        verticalArrangement = Arrangement.spacedBy(RmSpace.None.value)
    ) {
        if (!message.parts.isEmptyUIMessage()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.messageHeaderGap.value, Alignment.End),
            ) {
                ChatMessageAssistantAvatar(
                    message = message,
                    model = model,
                    assistant = assistant,
                    loading = loading,
                    modifier = Modifier.weight(1f)
                )
                ChatMessageUserAvatar(
                    message = message,
                    avatar = settings.userAvatar,
                    nickname = settings.userNickname,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(spacing.messageVertical.value))
        }
        CompositionLocalProvider(
            LocalTextStyle provides textStyle,
            LocalWorkspaceId provides assistant?.workspaceId?.toString(),
        ) {
            // 2.3.3：正文块必须按顺序竖排。2.3.2 为量间距把它裹进 Box，而 MessagePartsBlock
            // 会把「思考条 / 正文 / 工具卡片」作为多个兄弟节点发到这个槽位——Box 只有一个槽，
            // 兄弟节点全部叠在左上角，于是「思考了 0.4 秒」压在正文第一行上（实机截图）。
            Column(
                modifier = Modifier.testTag(MESSAGE_CONTENT_TAG),
                verticalArrangement = Arrangement.spacedBy(visual.contentBlockGap.value),
            ) {
                MessagePartsBlock(
                    visual = visual,
                    messageId = message.id,
                    assistant = assistant,
                    role = message.role,
                    parts = message.parts,
                    annotations = message.annotations,
                    loading = loading,
                    model = model,
                    onToolApproval = onToolApproval,
                    onToolAnswer = onToolAnswer,
                    onUserMessageClick = if (message.role == MessageRole.USER) onEdit else null,
                    onMessageLongPress = { pressedText ->
                        longPressQuote = pressedText
                        showActionsSheet = true
                    },
                )
            }

            message.translation?.let { translation ->
                Spacer(Modifier.height(spacing.messageVertical.value))
                CollapsibleTranslationText(
                    content = translation,
                    onClickCitation = {}
                )
            }
        }

        val showActions = if (lastMessage) {
            !loading
        } else {
            message.parts.isEmptyUIMessage().not()
        }

        val motionScheme = MaterialTheme.motionScheme
        // 2.3.2：操作行与用量行合成一个元信息块，顶边紧贴正文（0dp），块内那一段也是 0dp：
        // 两段的视觉留白由命中框内部的对称内缩给出（48dp 框里 18dp 图标 / 40dp 框里顶对齐的小字），
        // 不再各写各的 padding，也不会出现一边紧一边松。
        ChatMessageMetaBlock(visual = visual) {
            AnimatedVisibility(
                visible = showActions,
                enter = slideInVertically(motionScheme.defaultSpatialSpec()) { it / 2 } +
                    fadeIn(motionScheme.defaultEffectsSpec()),
                exit = slideOutVertically(motionScheme.fastSpatialSpec()) { it / 2 } +
                    fadeOut(motionScheme.fastEffectsSpec())
            ) {
                Column(
                    modifier = Modifier.animateContentSize(),
                    // 用户消息的操作区/时间戳跟内容一样靠右对齐，不再各自贴着整行左边
                    horizontalAlignment = if (visual.actionsFollowContentEdge) Alignment.End else Alignment.Start,
                ) {
                    ChatMessageActionButtons(
                        message = message,
                        onRegenerate = requestRegenerate,
                        node = node,
                        onUpdate = onUpdate,
                        onOpenActionSheet = {
                            // 从「更多」进来没有按下某一段，引用整条消息
                            longPressQuote = null
                            showActionsSheet = true
                        },
                    )
                }
            }
            // AnimatedVisibility 收起时仍是一个零高子节点，间距显式给出，避免多算一段
            if (showActions) {
                Spacer(Modifier.height(visual.metaGap.value))
            }
            ProvideTextStyle(textStyle) {
                ChatMessageNerdLine(message = message)
            }
        }

        // 文件列表不属于元信息块：它是内容的一部分，仍按内容间距分隔
        Spacer(Modifier.height(spacing.messageVertical.value))
        EditedFilesList(
            parts = message.parts,
            assistant = assistant,
        )

    }
    if (showActionsSheet) {
        ChatMessageActionsSheet(
            message = message,
            onEdit = onEdit,
            onCopy = { context.copyMessageToClipboard(message) },
            onQuote = {
                // 长按打开时引用被按下的那一段，从「更多」打开时引用整条消息
                val quoteText = longPressQuote ?: message.toText()
                longPressQuote = null
                onQuote(quoteText)
            },
            onDelete = requestDelete,
            onRegenerate = requestRegenerate,
            onShare = onShare,
            onFork = onFork,
            model = model,
            onSelectAndCopy = {
                showSelectCopySheet = true
            },
            isFavorite = isFavorite,
            onToggleFavorite = onToggleFavorite,
            onRequestTranslate = if (onTranslate != null) ({ showTranslateDialog = true }) else null,
            onRetryStep = onRetryStep,
            onWebViewPreview = {
                if (!preparingPreview) {
                    preparingPreview = true
                    previewScope.launch {
                        try {
                            val textContent = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                message.parts.filterIsInstance<UIMessagePart.Text>()
                                    .joinToString("\n\n") { it.text }.trim()
                            }
                            if (textContent.isBlank()) return@launch
                            val htmlContent = buildMarkdownPreviewHtml(context, textContent, colorScheme)
                            val contentId = WebViewContentCache.storeAsync(context.cacheDir, htmlContent)
                            navController.navigate(Screen.WebView(contentId = contentId))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            toaster.show("网页预览失败：${e.message.orEmpty()}", type = ToastType.Error)
                        } finally {
                            preparingPreview = false
                        }
                    }
                }
            },
            onDismissRequest = {
                showActionsSheet = false
            }
        )
    }

    if (showTranslateDialog && onTranslate != null) {
        LanguageSelectionDialog(
            onLanguageSelected = { language ->
                showTranslateDialog = false
                onTranslate(message, language)
            },
            onClearTranslation = {
                showTranslateDialog = false
                onClearTranslation(message)
            },
            onDismissRequest = { showTranslateDialog = false },
        )
    }

    if (showSelectCopySheet) {
        ChatMessageCopySheet(
            message = message,
            onQuoteSelection = onQuote,
            onDismissRequest = {
                showSelectCopySheet = false
            }
        )
    }
}

// 思考链折叠时默认保留的尾部步骤数
private const val COLLAPSED_VISIBLE_STEPS = 2

@OptIn(FlowPreview::class)
/** 正文块的 testTag：2.3.2 的元信息间距回归按它量「正文底」。 */
internal const val MESSAGE_CONTENT_TAG = "message_content"
internal const val MESSAGE_REASONING_LABEL_TAG = "message_reasoning_label"

/** 元信息块的 testTag：操作行与用量行都在里面。 */
internal const val MESSAGE_META_BLOCK_TAG = "message_meta_block"

/**
 * 消息下方的元信息块（2.3.2）：操作行与用量行装在同一个 Column 里。
 *
 * 两行之间的间距不由这个 Column 的 Arrangement 自动算，而是调用方显式 Spacer(metaGap)，
 * 这样「操作行收起」时不会凭空多出一段，间距永远等于规格里登记的那一档。
 */
@Composable
internal fun ChatMessageMetaBlock(
    visual: ChatMessageVisualSpec,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(MESSAGE_META_BLOCK_TAG),
        // 操作区/时间戳跟内容的对齐边一致：用户消息靠右，助手消息靠左
        horizontalAlignment = if (visual.actionsFollowContentEdge) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(RmSpace.None.value),
        content = content,
    )
}

@Composable
private fun MessagePartsBlock(
    /** RM-013：气泡缩进与段间距来自同一个视觉规格，不在这个子组件里重新判断角色。 */
    visual: ChatMessageVisualSpec,
    messageId: Uuid,
    assistant: Assistant?,
    role: MessageRole,
    model: Model?,
    parts: List<UIMessagePart>,
    annotations: List<UIMessageAnnotation>,
    loading: Boolean,
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String) -> Unit)? = null,
    onToolAnswer: ((toolCallId: String, answer: String) -> Unit)? = null,
    onUserMessageClick: (() -> Unit)? = null,
    /** 长按正文：把被按下的那一段交给上层，由上层打开统一的消息菜单 */
    onMessageLongPress: (String) -> Unit = {},
) {
    val context = LocalContext.current
    // 消息输出HapticFeedback
    val hapticFeedback = LocalHapticFeedback.current
    val settings = LocalSettings.current
    val partsState by rememberUpdatedState(parts)

    val handleClickCitation: (String) -> Unit = remember {
        handler@{ citationId ->
            partsState.forEach { part ->
                if (part is UIMessagePart.Tool && part.toolName == "search_web" && part.isExecuted) {
                    val outputText = part.output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
                    val items =
                        runCatching { JsonInstant.parseToJsonElement(outputText).jsonObject["items"]?.jsonArray }.getOrNull()
                            ?: return@forEach
                    items.forEach { item ->
                        val id = item.jsonObject["id"]?.jsonPrimitive?.content ?: return@forEach
                        val url = item.jsonObject["url"]?.jsonPrimitive?.content ?: return@forEach
                        if (citationId == id) {
                            context.openUrl(url)
                            return@handler
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(settings.displaySetting) {
        snapshotFlow { partsState }
            .debounce(50.milliseconds)
            .collect { parts ->
                if (parts.isNotEmpty() && loading && settings.displaySetting.enableMessageGenerationHapticEffect) {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                }
            }
    }

    // Render parts in original order (group thinking/tool as chain-of-thought)
    val groupedParts = remember(parts) { parts.groupMessageParts() }
    groupedParts.fastForEach { block ->
        when (block) {
            is MessagePartBlock.ThinkingBlock -> {
                if (block.steps.isNotEmpty()) {
                    val isReasoningOnlyBlock = block.steps.fastAll { it is ThinkingStep.ReasoningStep }
                    // 等待审批的工具不能折叠起来，否则用户看不到审批按钮，这一轮会一直卡在等待审批
                    val firstPendingIndex = block.steps.indexOfFirst { it is ThinkingStep.ToolStep && it.tool.isPending }
                    val collapsedVisibleCount = if (firstPendingIndex == -1) {
                        COLLAPSED_VISIBLE_STEPS
                    } else {
                        maxOf(COLLAPSED_VISIBLE_STEPS, block.steps.size - firstPendingIndex)
                    }
                    ChainOfThought(
                        modifier = if (loading) Modifier else Modifier.animateContentSize(),
                        steps = block.steps,
                        collapsedVisibleCount = collapsedVisibleCount,
                        collapsedAdaptiveWidth = isReasoningOnlyBlock,
                        cardColors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = settings.displaySetting.bubbleOpacity),
                        ),
                    ) { step ->
                        when (step) {
                            is ThinkingStep.ReasoningStep -> {
                                key(step.reasoning.createdAt) {
                                    ChatMessageReasoningStep(
                                        reasoning = step.reasoning,
                                        model = model,
                                        assistant = assistant,
                                        collapsedAdaptiveWidth = isReasoningOnlyBlock,
                                    )
                                }
                            }

                            is ThinkingStep.ToolStep -> {
                                key(step.tool.toolCallId.ifBlank { step.hashCode().toString() }) {
                                    ChatMessageToolStep(
                                        tool = step.tool,
                                        loading = loading && !step.tool.isExecuted,
                                        assistant = assistant,
                                        onToolApproval = onToolApproval,
                                        onToolAnswer = onToolAnswer,
                                    )
                                }
                            }

                            is ThinkingStep.ServerToolStep -> {
                                key(step.tool.toolCallId.ifBlank { step.hashCode().toString() }) {
                                    ChatMessageServerToolStep(tool = step.tool)
                                }
                            }

                            is ThinkingStep.NoticeStep -> ChatMessageNoticeStep(notice = step.notice)
                        }
                    }
                }
            }

            is MessagePartBlock.ChartBlock -> key(block.index) {
                val spec = remember(block.tool.input) { ChartSpec.fromJson(block.tool.inputAsJson()) }
                spec?.let { ChartCard(spec = it) }
            }

            is MessagePartBlock.ContentBlock -> key(block.index) {
                when (val part = block.part) {
                    is UIMessagePart.Text -> {
                        // 只有正在生成的最后一段文字可能停在没写完的语法上
                        val streamingText = loading && block.index == parts.lastIndex
                        // 每个 token 都换一个新字符串会让 Markdown 整段重解析；流式期间按 ~20fps
                        // 采样显示，停止生成时立即切回完整原文。
                        val displayText = rememberThrottledStreamingText(part.text, streamingText, messageId = messageId)
                        // 正则替换会不断产生新的 String，每次都重算会让 Markdown 重新解析；
                        // 只在文本或助手规则变化时算一次，其余重组直接复用。
                        val userVisibleText = remember(displayText, assistant) {
                            displayText.replaceRegexes(
                                assistant = assistant,
                                scope = AssistantAffectScope.USER,
                                visual = true,
                            )
                        }
                        val assistantVisibleText = remember(displayText, assistant) {
                            displayText.replaceRegexes(
                                assistant = assistant,
                                scope = AssistantAffectScope.ASSISTANT,
                                visual = true,
                            )
                        }
                        val textContent = @Composable {
                            if (role == MessageRole.USER) {
                                ChatMessageBubble(
                                    role = role,
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = settings.displaySetting.bubbleOpacity),
                                    onClick = { onUserMessageClick?.invoke() },
                                    onLongPress = { onMessageLongPress(userVisibleText) },
                                    // 用户气泡不占满整行，和助手的回复错开
                                    modifier = Modifier
                                        .padding(start = visual.contentStartInset.value)
                                        .animateContentSize(),
                                ) {
                                    MarkdownBlock(
                                        content = userVisibleText,
                                        onClickCitation = handleClickCitation
                                    )
                                }
                            } else {
                                if (settings.displaySetting.showAssistantBubble) {
                                    val content = assistantVisibleText
                                    val splitByParagraph = settings.displaySetting.splitAssistantBubbleByParagraph
                                    // 拆成多个气泡只影响显示，消息本身还是一条
                                    val paragraphs = remember(content, splitByParagraph) {
                                        if (splitByParagraph) {
                                            splitMarkdownParagraphs(content).ifEmpty { listOf(content) }
                                        } else {
                                            listOf(content)
                                        }
                                    }
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(
                                            RmTheme.chat.bubbleParagraphGap.value,
                                        )
                                    ) {
                                        paragraphs.fastForEachIndexed { index, paragraph ->
                                            key(index) {
                                                ChatMessageBubble(
                                                    role = role,
                                                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = settings.displaySetting.bubbleOpacity),
                                                    onLongPress = { onMessageLongPress(paragraph) },
                                                    modifier = if (streamingText) Modifier else Modifier.animateContentSize(),
                                                ) {
                                                    MarkdownBlock(
                                                        content = paragraph,
                                                        streaming = streamingText && index == paragraphs.lastIndex,
                                                        onClickCitation = handleClickCitation,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    MarkdownBlock(
                                        content = assistantVisibleText,
                                        streaming = streamingText,
                                        onClickCitation = handleClickCitation,
                                        modifier = if (streamingText) Modifier else Modifier.animateContentSize()
                                    )
                                }
                            }
                        }

                        // Markdown 由 BetterText 渲染，要用它自己的选择容器；生成中也可以选择
                        SelectableContent {
                            textContent()
                        }
                    }

                    is UIMessagePart.Video -> {
                        ChatMessageMediaTile(
                            icon = HugeIcons.Video01,
                            onClick = { context.openLocalFile(part.url) },
                        )
                    }

                    is UIMessagePart.Audio -> {
                        ChatMessageMediaTile(
                            icon = HugeIcons.MusicNote03,
                            onClick = { context.openLocalFile(part.url) },
                        )
                    }

                    is UIMessagePart.Image -> {
                        val isImageLoading =
                            part.url.isBlank() || part.url.matches(Regex("^data:image/[^;]*;base64,\\s*$"))
                        if (isImageLoading) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(MaterialTheme.shapes.large)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .shimmer(isLoading = true)
                            )
                        } else {
                            ZoomableAsyncImage(
                                model = part.url,
                                contentDescription = "${stringResource(R.string.code_block_preview)} " +
                                    "${stringResource(R.string.media_kind_image)} ${parts.take(block.index + 1).count { it is UIMessagePart.Image }}",
                                modifier = Modifier
                                    .clip(MaterialTheme.shapes.large)
                                    .height(72.dp),
                                // RM-005：缩略图按 72dp 解码，不再按布局约束退回原图尺寸
                                decodeHeight = 72.dp,
                            )
                        }
                    }

                    is UIMessagePart.Document -> {
                        ChatMessageDocumentChip(part, onClick = { context.openLocalFile(part.url) })
                    }

                    else -> {
                        // Skip unknown part types (e.g., deprecated ToolCall, ToolResult, Search)
                    }
                }
            }
        }
    }

    // Annotations (always rendered at the end)
    if (annotations.isNotEmpty()) {
        ChatMessageCitations(annotations = annotations)
    }
}

/**
 * 消息气泡：大圆角，靠头像一侧的顶角收紧；可点击时按下其余圆角也跟着收紧。
 *
 * RM-011/013：圆角数值来自 [me.rerere.rikkahub.ui.theme.RmShapeTokens]，内边距来自
 * [me.rerere.rikkahub.ui.theme.RmChatTokens]，这里不再写死 dp。
 */
@Composable
private fun ChatMessageBubble(
    role: MessageRole,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressProgress by animatePressProgress(interactionSource)
    // 长按在手指按下约 500ms 就触发；如果这时立刻弹出底部菜单，新窗口会在手指抬起前
    // 抢走后续的 up 事件，按下态与涟漪永远收不到抬起，Compose 的空闲检测也就一直等不到
    // 静止（ChatMessageMenuTest#longPress 实测为 pending recompositions）。这里先记住
    // “已经长按”，等手指真正抬起后再打开菜单。
    val pressed by interactionSource.collectIsPressedAsState()
    val latestOnLongPress by rememberUpdatedState(onLongPress)
    var longPressPending by remember { mutableStateOf(false) }
    LaunchedEffect(longPressPending, pressed) {
        if (longPressPending && !pressed) {
            longPressPending = false
            latestOnLongPress?.invoke()
        }
    }
    val shapeTokens = RmTheme.shapes
    val chatTokens = RmTheme.chat
    val shape = shapeTokens.bubbleShape(
        isUser = role == MessageRole.USER,
        pressProgress = pressProgress,
    )
    val contentColor = contentColorFor(color)
    Box(
        modifier = modifier
            .testTag("chat_message_bubble")
            .clipDrawing(shape)
            .background(color)
            // 点击与长按必须挂在同一个手势检测器上：两个指针处理器抢同一串事件时，
            // 长按后按下态收不到抬起，Compose 的空闲检测会一直等不到静止
            // （实测 ChatMessageMenuTest#longPress... 报 ComposeNotIdleException）。
            .then(
                if (onLongPress != null) {
                    Modifier.combinedClickable(
                        interactionSource = interactionSource,
                        indication = ripple(),
                        onClick = { onClick?.invoke() },
                        onLongClick = { longPressPending = true },
                    )
                } else if (onClick != null) {
                    Modifier.clickable(interactionSource = interactionSource, indication = ripple(), onClick = onClick)
                } else {
                    Modifier
                },
            )
            // MarkdownBlock 自带 4dp 的水平内边距
            .padding(
                horizontal = chatTokens.bubblePaddingHorizontal.value,
                vertical = chatTokens.bubblePaddingVertical.value,
            ),
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
    }
}

/**
 * 只裁剪绘制内容，不像 [clip] 那样把形状设成图层轮廓。
 *
 * 四个角半径不同时图层轮廓是 Path，Compose 判断触摸点是否落在轮廓内时用 Path 求交，
 * 坐标超过 8192px 后 float 精度不够，求交结果为空，长消息下半部分（例如展开的长代码块）就收不到触摸了。
 */
private fun Modifier.clipDrawing(shape: Shape): Modifier = drawWithCache {
    val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
    onDrawWithContent {
        clipPath(path) { this@onDrawWithContent.drawContent() }
    }
}

@Composable
private fun ChatMessageCitations(annotations: List<UIMessageAnnotation>) {
    var expand by remember { mutableStateOf(false) }
    val urls = remember(annotations) {
        annotations.map { annotation ->
            when (annotation) {
                is UIMessageAnnotation.UrlCitation -> annotation.url
            }
        }
    }
    Column(
        modifier = Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
        verticalArrangement = Arrangement.spacedBy(RmTheme.chat.bubbleParagraphGap.value),
    ) {
        ChatMessageFileChip(
            text = stringResource(R.string.citations_count, annotations.size),
            onClick = { expand = !expand },
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = { FaviconRow(urls = urls, size = 18.dp) },
        )
        if (expand) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                ProvideTextStyle(
                    MaterialTheme.typography.labelMedium.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(RmSpace.Md.value),
                        verticalArrangement = Arrangement.spacedBy(RmTheme.chat.annotationBlockGap.value)
                    ) {
                        annotations.fastForEachIndexed { index, annotation ->
                            when (annotation) {
                                is UIMessageAnnotation.UrlCitation -> {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(
                                            RmTheme.chat.annotationRowGap.value,
                                        )
                                    ) {
                                        Favicon(
                                            annotation.url,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Text(
                                            text = buildAnnotatedString {
                                                append("${index + 1}. ")
                                                withLink(LinkAnnotation.Url(annotation.url)) {
                                                    append(annotation.title.urlDecode())
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
