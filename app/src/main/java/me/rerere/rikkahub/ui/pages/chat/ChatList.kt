package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalScrollCaptureInProgress
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.getAssistantById
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.data.model.getChatModelOf
import me.rerere.rikkahub.data.model.withConversation
import me.rerere.rikkahub.service.ChatError
import me.rerere.rikkahub.ui.components.message.ChatMessage
import me.rerere.rikkahub.ui.components.ui.ErrorCardsDisplay
import me.rerere.rikkahub.ui.pages.quickstart.QuickStartCard
import me.rerere.rikkahub.ui.theme.ChatFontProvider
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.utils.plus
import me.rerere.ui.components.ListSelectableItem
import kotlin.math.roundToInt
import kotlin.uuid.Uuid

private const val TAG = "ChatList"
private const val LOADING_INDICATOR_KEY = "LoadingIndicator"
private const val SCROLL_BOTTOM_KEY = "ScrollBottomKey"
private const val LOAD_EARLIER_KEY = "LoadEarlierMessages"

@Composable
fun ChatList(
    innerPadding: PaddingValues,
    conversation: Conversation,
    state: LazyListState,
    previewListState: LazyListState,
    messageWindow: ChatMessageWindowState,
    selectionState: ChatSelectionState,
    scrollAnchor: ChatScrollAnchorState,
    loading: Boolean,
    compressing: Boolean = false,
    processingStatus: String? = null,
    previewMode: Boolean,
    onPreviewModeChange: (Boolean) -> Unit,
    settings: Settings,
    hazeState: HazeState,
    errors: List<ChatError> = emptyList(),
    onDismissError: (Uuid) -> Unit = {},
    onClearAllErrors: () -> Unit = {},
    onRegenerate: (UIMessage) -> Unit = {},
    onEdit: (UIMessage) -> Unit = {},
    onRetryStep: (UIMessage) -> Unit = {},
    onQuote: (String) -> Unit = {},
    onForkMessage: (UIMessage) -> Unit = {},
    onDelete: (UIMessage) -> Unit = {},
    onUpdateMessage: (MessageNode) -> Unit = {},
    onClickSuggestion: (String) -> Unit = {},
    onTranslate: ((UIMessage, java.util.Locale) -> Unit)? = null,
    onClearTranslation: (UIMessage) -> Unit = {},
    onJumpToMessage: (Uuid) -> Unit = {},
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String) -> Unit)? = null,
    onToolAnswer: ((toolCallId: String, answer: String) -> Unit)? = null,
    onToggleFavorite: ((MessageNode) -> Unit)? = null,
    onConversationSystemPromptChange: ((String?) -> Unit)? = null,
    onLoadOlderHistory: (suspend () -> Boolean)? = null,
    onRequestFullHistory: (suspend () -> Unit)? = null,
) {
    val previewProgress = rememberPreviewSwipeProgress(previewMode)
    val scope = rememberCoroutineScope()
    val currentPreviewMode by rememberUpdatedState(previewMode)
    // 从屏幕边缘滑进概览也会走这里，不能只依赖菜单按钮补齐历史。
    LaunchedEffect(previewMode) {
        if (previewMode) onRequestFullHistory?.invoke()
    }
    val currentOnPreviewModeChange by rememberUpdatedState(onPreviewModeChange)
    val currentConversation by rememberUpdatedState(conversation)
    val swipeToConversationMap by rememberUpdatedState(settings.displaySetting.swipeToConversationMap)
    val layoutDirection = LocalLayoutDirection.current
    val layoutDirectionSign = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
    // 概览页只在露出来的时候组合，平时不占资源
    val showPreview by remember { derivedStateOf { previewProgress.value > 0f } }
    val showNormal by remember { derivedStateOf { previewProgress.value < 1f } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .previewSwipeGesture(
                progress = previewProgress,
                scope = scope,
                layoutDirection = layoutDirection,
                // 关掉左滑进入后，从菜单打开的对话地图仍然可以右滑返回
                canEnterPreview = { swipeToConversationMap && currentConversation.messageNodes.isNotEmpty() },
                isPreviewMode = { currentPreviewMode },
                onPreviewModeChange = { currentOnPreviewModeChange(it) },
            ),
    ) {
        // 两页像翻页一样整体平移：聊天页向左滑出，概览页从右侧跟进
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = previewProgress.value
                    translationX = -p * size.width * layoutDirectionSign
                    alpha = if (showNormal) 1f - p * 0.4f else 0f
                },
        ) {
            ChatListNormal(
                innerPadding = innerPadding,
                conversation = conversation,
                state = state,
                messageWindow = messageWindow,
                scrollAnchor = scrollAnchor,
                loading = loading,
                compressing = compressing,
                processingStatus = processingStatus,
                settings = settings,
                hazeState = hazeState,
                errors = errors,
                onDismissError = onDismissError,
                onClearAllErrors = onClearAllErrors,
                onRegenerate = onRegenerate,
                onEdit = onEdit,
                onRetryStep = onRetryStep,
                onQuote = onQuote,
                onForkMessage = onForkMessage,
                onDelete = onDelete,
                onUpdateMessage = onUpdateMessage,
                onClickSuggestion = onClickSuggestion,
                onTranslate = onTranslate,
                onClearTranslation = onClearTranslation,
                onToolApproval = onToolApproval,
                onToolAnswer = onToolAnswer,
                onToggleFavorite = onToggleFavorite,
                onConversationSystemPromptChange = onConversationSystemPromptChange,
                selectionState = selectionState,
                onLoadOlderHistory = onLoadOlderHistory,
                onRequestFullHistory = onRequestFullHistory,
            )
        }

        if (showPreview) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = previewProgress.value
                        translationX = (1f - p) * size.width * layoutDirectionSign
                        alpha = 0.4f + p * 0.6f
                    },
            ) {
                ChatListPreview(
                    innerPadding = innerPadding,
                    conversation = conversation,
                    chatListState = state,
                    listState = previewListState,
                    messageStart = messageWindow.start,
                    messageTopOffset = messageWindow.topOffset,
                    settings = settings,
                    hazeState = hazeState,
                    onJumpToMessage = onJumpToMessage,
                )
            }
        }
    }
}

// 顶部渐隐：消息滚到标题栏下面时逐渐透明，从状态栏一直淡出到标题栏下沿之外，保证标题可读。
// 让内容自己变透明而不是盖一层背景色，背景图和动态渐变背景才不会被盖住。
internal fun Modifier.topFadingEdge(height: Dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
        val fadeHeight = height.toPx()
        val brush = Brush.verticalGradient(
            0f to Color.Transparent,
            0.6f to Color.Black.copy(alpha = 0.15f),
            1f to Color.Black,
            startY = 0f,
            endY = fadeHeight,
        )
        onDrawWithContent {
            drawContent()
            drawRect(brush, size = Size(size.width, fadeHeight), blendMode = BlendMode.DstIn)
        }
    }

@Composable
private fun ChatListNormal(
    innerPadding: PaddingValues,
    conversation: Conversation,
    state: LazyListState,
    messageWindow: ChatMessageWindowState,
    scrollAnchor: ChatScrollAnchorState,
    loading: Boolean,
    compressing: Boolean,
    processingStatus: String? = null,
    settings: Settings,
    hazeState: HazeState,
    errors: List<ChatError>,
    onDismissError: (Uuid) -> Unit,
    onClearAllErrors: () -> Unit,
    onRegenerate: (UIMessage) -> Unit,
    onEdit: (UIMessage) -> Unit,
    onRetryStep: (UIMessage) -> Unit = {},
    onQuote: (String) -> Unit = {},
    onForkMessage: (UIMessage) -> Unit,
    onDelete: (UIMessage) -> Unit,
    onUpdateMessage: (MessageNode) -> Unit,
    onClickSuggestion: (String) -> Unit,
    onTranslate: ((UIMessage, java.util.Locale) -> Unit)?,
    onClearTranslation: (UIMessage) -> Unit,
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String) -> Unit)? = null,
    onToolAnswer: ((toolCallId: String, answer: String) -> Unit)? = null,
    onToggleFavorite: ((MessageNode) -> Unit)? = null,
    onConversationSystemPromptChange: ((String?) -> Unit)? = null,
    selectionState: ChatSelectionState,
    onLoadOlderHistory: (suspend () -> Boolean)? = null,
    onRequestFullHistory: (suspend () -> Unit)? = null,
) {
    val spacing = RmTheme.spacing
    val scope = rememberCoroutineScope()
    val loadingState by rememberUpdatedState(loading)
    var isRecentScroll by remember { mutableStateOf(false) }
    val conversationUpdated by rememberUpdatedState(conversation)
    // 是否跟随最新消息：只由用户手势和“回到底部”决定，不能用换数组那一帧的 layoutInfo 推断。
    // 发送时 ensureFullHistory 会把最近一页(120 条)换成全量(上万条)，LazyColumn 这一帧按
    // index 0 布局，旧写法会把它误判成“用户不在底部”，窗口因此停在 0，屏幕直接跳到最早一页，
    // 生成结束裁回一页后又回到最新一页——就是 RM-002 的“跳回历史再跳回底部”。
    var followingLatest by remember(conversation.id) { mutableStateOf(true) }
    var loadingOlderHistory by remember(conversation.id) { mutableStateOf(false) }
    val followingLatestState by rememberUpdatedState(followingLatest)
    // 换数组时先把窗口起点平移到新坐标系，这一步只在 historyStart 变化时写一次状态。
    messageWindow.rebaseHistory(conversation.historyStart, conversation.messageNodes.size, conversation.hasOlderHistory)
    LaunchedEffect(state, conversation.id) {
        state.interactionSource.interactions.collect { interaction ->
            if (interaction is androidx.compose.foundation.interaction.DragInteraction.Start) {
                followingLatest = false
            }
        }
    }
    LaunchedEffect(conversation.messageNodes.size) {
        messageWindow.sync(conversation.messageNodes.size, atBottom = followingLatestState && !loadingOlderHistory)
    }
    // 坐标映射只由窗口产出这一份快照；锚点从这里读，不再另存 start/offset 拷贝。
    val coordinates = messageWindow.coordinates(conversation.messageNodes.size)
    val windowStart = coordinates.start
    // 数据库分页会把更早的页拼到数组前面；窗口仍只交给 LazyColumn 一页，
    // 否则“加载更早”每次都会把 Key 表扩大一页，万条会话又回到线性变慢。
    val windowEnd = coordinates.endExclusive
    val visibleNodes = conversation.messageNodes.subList(windowStart, windowEnd)
    val topOffset = coordinates.topOffset
    SideEffect { scrollAnchor.updateWindow(coordinates) }
    val density = LocalDensity.current
    val activity = androidx.activity.compose.LocalActivity.current as? me.rerere.rikkahub.RouteActivity

    val currentSettings by rememberUpdatedState(settings.displaySetting)
    val currentPadding by rememberUpdatedState(innerPadding)
    val currentDensity by rememberUpdatedState(density)
    DisposableEffect(activity, state, scope) {
        val listener: (Boolean) -> Boolean = { isVolumeUp ->
            if (currentSettings.enableVolumeKeyScroll) {
                // 列表视口包含标题栏和输入区遮住的部分，翻页时只按可见区域计算
                val coveredPx = with(currentDensity) {
                    (currentPadding.calculateTopPadding() + 32.dp + currentPadding.calculateBottomPadding()).toPx()
                }
                val scrollAmount = (state.layoutInfo.viewportSize.height - coveredPx).coerceAtLeast(0f) *
                    currentSettings.volumeKeyScrollRatio
                // 用户主动翻页同样退出跟随，否则下一条消息会把窗口和视口一起拽回底部
                followingLatest = false
                scope.launch { state.scrollBy(if (isVolumeUp) -scrollAmount else scrollAmount) }
                true
            } else {
                false
            }
        }
        activity?.volumeKeyListeners?.add(listener)
        onDispose {
            activity?.volumeKeyListeners?.remove(listener)
        }
    }

    fun List<LazyListItemInfo>.isAtBottom(): Boolean {
        val lastItem = lastOrNull() ?: return false
        val inputBarHeight = with(density) { innerPadding.calculateBottomPadding().toPx() }
        val lastPos = lastItem.offset + lastItem.size
        val inputPos = (state.layoutInfo.viewportEndOffset - inputBarHeight.roundToInt())
        // println("lastPos = $lastPos, inputPos = $inputPos  | ${lastPos <= inputPos - 8}")
        return lastPos <= inputPos - 8
    }

    // 聊天选择
    val selectedItems = selectionState.selectedItems
    var showExportSheet by remember { mutableStateOf(false) }

    // 普通阅读保留键盘 delta 补偿；用户回合置顶时按窗口高度补白，不把锚点滚到标题栏下。
    scrollAnchor.ImeAutoScroller(listState = state)
    val lastNodeMinHeight = scrollAnchor.rememberLastNodeMinHeight(
        listState = state,
        nodes = conversation.messageNodes,
        bottomKey = SCROLL_BOTTOM_KEY,
    )

    val assistant = remember(
        settings.assistants,
        conversation.assistantId,
        conversation.config,
        conversation.modeInjectionIds,
        conversation.lorebookIds,
    ) {
        // 工作区等配置在会话开始后以会话上固定的为准
        settings.getAssistantById(conversation.assistantId)?.withConversation(conversation)
    }
    val modelById = remember(settings.providers) {
        settings.providers
            .flatMap { it.models }
            .associateBy { it.id }
    }
    // 用户停在历史里发送新消息时，锚点在全量末尾、窗口还停在旧页；窗口不跟过去，
    // animateScrollToItem 只能在旧页里滚到最后一格，看起来就像“没跳过去”。
    LaunchedEffect(scrollAnchor.nodeId, conversation.id, conversation.historyStart, conversation.messageNodes.size) {
        if (!scrollAnchor.hasActiveAnchorRequest) return@LaunchedEffect
        val anchorId = scrollAnchor.nodeId ?: return@LaunchedEffect
        val arrayIndex = conversationUpdated.messageNodes.indexOfFirst { it.id == anchorId }
        if (arrayIndex >= 0) {
            messageWindow.ensureVisible(arrayIndex, conversationUpdated.messageNodes.size)
        }
    }
    val lastMessageIndex = visibleNodes.lastIndex
    val windowAtLatest = windowEnd == conversation.messageNodes.size
    val windowAtLatestState by rememberUpdatedState(windowAtLatest)
    // 会话坐标整体换掉时（发送前换全量、生成结束裁回最近一页），LazyColumn 的 key 表被替换，
    // 视口会停在新数组的第 0 行。跟随时必须显式落回最后一行，否则用户生成结束就被丢回本页开头。
    LaunchedEffect(conversation.id, conversation.historyStart, messageWindow.start) {
        if (followingLatestState && windowAtLatestState && !loadingOlderHistory) {
            state.requestScrollToItem((visibleNodes.lastIndex + topOffset).coerceAtLeast(0))
        }
    }
    LaunchedEffect(state, conversation.id) {
        snapshotFlow {
            // A locally older page has its own bottom row; it is not the conversation's end.
            !loadingOlderHistory && windowAtLatestState && !state.isScrollInProgress &&
                !state.canScrollForward && state.layoutInfo.visibleItemsInfo.any { it.key == SCROLL_BOTTOM_KEY }
        }.collect { atActualBottom ->
            if (atActualBottom) followingLatest = true
        }
    }
    LaunchedEffect(conversation.historyComplete, conversation.messageNodes.size) {
        if (conversation.historyComplete) {
            messageWindow.completeHistory(conversation.messageNodes.size)
        }
    }
    // 流式输出时会频繁重组，只在相关配置变了才重新查找模型
    val needsSetup =
        remember(
            settings.init,
            settings.providers,
            settings.chatModelId,
            settings.assistants,
            conversation.assistantId,
            conversation.config
        ) {
            !settings.init && settings.getChatModelOf(conversation) == null
        }

    Box(
        modifier = Modifier
            .fillMaxSize(),
    ) {
        // 自动滚动到底部
        if (settings.displaySetting.enableAutoScroll) {
            LaunchedEffect(state) {
                snapshotFlow { state.layoutInfo.visibleItemsInfo }.collect { visibleItemsInfo ->
                    // println("is bottom = ${visibleItemsInfo.isAtBottom()}, scroll = ${state.isScrollInProgress}, can_scroll = ${state.canScrollForward}, loading = $loading")
                    if (!state.isScrollInProgress && loadingState && scrollAnchor.autoFollow &&
                        followingLatestState && windowAtLatestState && !loadingOlderHistory
                    ) {
                        if (visibleItemsInfo.isAtBottom()) {
                            state.requestScrollToItem((state.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
                            // Log.i(TAG, "ChatList: scroll to ${conversationUpdated.messageNodes.lastIndex}")
                        }
                    }
                }
            }
        }

        // 判断最近是否滚动
        LaunchedEffect(state.isScrollInProgress) {
            if (state.isScrollInProgress) {
                isRecentScroll = true
                delay(1500)
                isRecentScroll = false
            } else {
                delay(1500)
                isRecentScroll = false
            }
        }

        ChatFontProvider(displaySetting = settings.displaySetting) {
            // 宽屏下把消息列限制在 CHAT_CONTENT_MAX_WIDTH 并居中，避免正文一行横跨整块平板
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    state = state,
                    // 顶部留白放进 contentPadding，让消息可以滚动到透明标题栏下面
                    contentPadding = PaddingValues(spacing.messageListPadding.value) + PaddingValues(
                        top = innerPadding.calculateTopPadding(),
                        bottom = 32.dp + innerPadding.calculateBottomPadding(),
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    // RM-013：消息之间的间距由 ChatLayoutRhythm 按角色决定，列表本身不再给统一间距
                    verticalArrangement = Arrangement.spacedBy(RmSpace.None.value),
                    modifier = Modifier
                        .widthIn(max = CHAT_CONTENT_MAX_WIDTH)
                        .fillMaxWidth()
                        .topFadingEdge(innerPadding.calculateTopPadding() + 24.dp)
                        .hazeSource(state = hazeState),
                ) {
                    if (topOffset != 0) {
                        item(key = LOAD_EARLIER_KEY) {
                            TextButton(
                                enabled = !loadingOlderHistory,
                                onClick = {
                                    if (loadingOlderHistory) return@TextButton
                                    // 记录当前第一条可见消息，扩窗/翻页后把它按原偏移放回原位，避免跳到更早内容
                                    val anchor = state.layoutInfo.visibleItemsInfo
                                        .firstOrNull { it.key != LOAD_EARLIER_KEY }
                                    loadingOlderHistory = true
                                    followingLatest = false
                                    scrollAnchor.onUserScroll()
                                    scope.launch {
                                        try {
                                            if (conversation.hasOlderHistory && onLoadOlderHistory != null) {
                                                // Wait for the loaded prefix to reach this composition before
                                                // choosing its first row. Do not arm a reset for a later refill.
                                                if (!onLoadOlderHistory.invoke()) return@launch
                                                val oldOrigin = conversation.historyStart
                                                val updated = withTimeoutOrNull(5_000) {
                                                    snapshotFlow { conversationUpdated }.first {
                                                        it.id != conversation.id || it.historyStart != oldOrigin
                                                    }
                                                } ?: return@launch
                                                val oldFirst = conversation.messageNodes.firstOrNull()?.id
                                                    ?: return@launch
                                                if (updated.id != conversation.id) return@launch
                                                val prependedCount = updated.messageNodes.asSequence()
                                                    .take(messageWindow.pageSize + 1).indexOfFirst { it.id == oldFirst }
                                                val headerRow = messageWindow.showPrependedPage(
                                                    oldOrigin, updated.historyStart, prependedCount,
                                                ) ?: return@launch
                                                // 数据库把更早一页拼到前面后，按点击前第一条可见消息的稳定 id
                                                // 重新定位并保留原偏移；直接落到新页顶部会把正在读的那一屏顶走。
                                                val anchorKey = anchor?.key as? Uuid
                                                val anchorArrayIndex = anchorKey?.let { key ->
                                                    updated.messageNodes.indexOfFirst { it.id == key }
                                                } ?: -1
                                                if (anchorArrayIndex >= 0) {
                                                    withFrameNanos { }
                                                    state.scrollToItem(
                                                        messageWindow.localIndex(anchorArrayIndex),
                                                        anchor?.offset ?: 0,
                                                    )
                                                } else {
                                                    state.requestScrollToItem(headerRow)
                                                }
                                            } else {
                                                messageWindow.loadOlder()
                                                withFrameNanos { }
                                                val nodeIndex = anchor?.key?.let { key ->
                                                    conversationUpdated.messageNodes.indexOfFirst { it.id == key }
                                                } ?: -1
                                                if (nodeIndex >= 0) {
                                                    state.scrollToItem(
                                                        messageWindow.localIndex(nodeIndex),
                                                        anchor?.offset ?: 0,
                                                    )
                                                }
                                            }
                                        } finally {
                                            loadingOlderHistory = false
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("chat_load_older"),
                            ) {
                                Text(if (loadingOlderHistory) stringResource(R.string.chat_page_load_older_loading) else stringResource(R.string.chat_page_load_older))
                            }
                        }
                    }
                    itemsIndexed(
                        items = visibleNodes,
                        key = { index, item -> item.id },
                        // 长会话里节点复用比重建便宜：显式声明内容类型，Compose 才有机会跨节点复用布局，
                        // 滚动到几千条时掉帧明显更少（RM-002 的稳定 Key/内容类型部分）。
                        contentType = { _, _ -> "message-node" },
                    ) { index, node ->
                        // 同角色连续消息贴紧成一组，换人说话拉开距离；窗口外的上一条也要看，
                        // 否则「加载更早」之后第一条消息的分组会被算错。
                        val actor = node.currentMessage.role.toChatMessageActor()
                        val previousActor = conversation.messageNodes
                            .getOrNull(windowStart + index - 1)
                            ?.currentMessage
                            ?.role
                            ?.toChatMessageActor()
                        val gapAbove = ChatLayoutRhythm.gapAbove(previousActor, actor, spacing)
                        Column(
                            modifier = Modifier
                                .padding(top = gapAbove.value)
                                .then(
                                    if (windowAtLatest && index == lastMessageIndex) {
                                        Modifier.chatAnchorMinHeight(lastNodeMinHeight)
                                    } else {
                                        Modifier
                                    }
                                ),
                            verticalArrangement = Arrangement.spacedBy(spacing.messageHeaderGap.value),
                        ) {
                            ListSelectableItem(
                                key = node.id,
                                modifier = if (node.id == scrollAnchor.nodeId) {
                                    Modifier.chatAnchorMessage(scrollAnchor)
                                } else {
                                    Modifier
                                },
                                onSelectChange = {
                                    if (!selectedItems.contains(node.id)) {
                                        selectedItems.add(node.id)
                                    } else {
                                        selectedItems.remove(node.id)
                                    }
                                },
                                selectedKeys = selectedItems,
                                enabled = selectionState.selecting,
                            ) {
                                ChatMessage(
                                    node = node,
                                    model = node.currentMessage.modelId?.let(modelById::get)
                                        ?: node.currentMessage.snapshotModel(),
                                    assistant = assistant,
                                    loading = loading && !compressing && windowAtLatest && index == lastMessageIndex,
                                    onRegenerate = {
                                        onRegenerate(node.currentMessage)
                                    },
                                    onEdit = {
                                        onEdit(node.currentMessage)
                                    },
                                    onRetryStep = if (!loading && !compressing && windowAtLatest && index == lastMessageIndex) {
                                        { onRetryStep(node.currentMessage) }
                                    } else null,
                                    onQuote = onQuote,
                                    onFork = {
                                        onForkMessage(node.currentMessage)
                                    },
                                    onDelete = onDelete,
                                    onShare = {
                                        // 默认选中从第一条到这一条；窗口态先补齐，避免“分享”只包含最近一页。
                                        scope.launch {
                                            onRequestFullHistory?.invoke()
                                            val nodes = conversationUpdated.messageNodes
                                            val target = nodes.indexOfFirst { it.id == node.id }
                                            if (target >= 0) {
                                                selectionState.start(nodes.subList(0, target + 1).map { it.id })
                                            }
                                        }
                                    },
                                    onUpdate = {
                                        onUpdateMessage(it)
                                    },
                                    isFavorite = node.isFavorite,
                                    onToggleFavorite = {
                                        onToggleFavorite?.invoke(node)
                                    },
                                    onTranslate = onTranslate,
                                    onClearTranslation = onClearTranslation,
                                    onToolApproval = onToolApproval,
                                    onToolAnswer = onToolAnswer,
                                    lastMessage = windowAtLatest && index == lastMessageIndex,
                                )
                            }
                            // 加载行必须在补白上方，同步测量避免回复变短时列表上下抖动。
                            if (loading && windowAtLatest && index == lastMessageIndex) {
                                ChatLoadingIndicator(
                                    processingStatus = processingStatus,
                                    modifier = Modifier.align(Alignment.CenterHorizontally),
                                )
                            }
                        }
                    }

                    if (windowEnd < conversation.messageNodes.size) {
                        item(key = "LOAD_NEWER") {
                            TextButton(
                                onClick = {
                                    followingLatest = false
                                    scrollAnchor.onUserScroll()
                                    messageWindow.loadNewer(conversation.messageNodes.size)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("chat_load_newer"),
                            ) {
                                Text(stringResource(R.string.chat_page_load_newer))
                            }
                        }
                    }

                    if (!loading && assistant?.allowConversationSystemPrompt == true &&
                        onConversationSystemPromptChange != null) {
                        item(key = "ConversationSystemPrompt") {
                            ConversationSystemPromptButton(
                                customSystemPrompt = conversation.customSystemPrompt,
                                onSystemPromptChange = onConversationSystemPromptChange,
                            )
                        }
                    }

                    // 空会话没有最后一条消息承载加载行。
                    if (loading && conversation.messageNodes.isEmpty()) {
                        item(LOADING_INDICATOR_KEY) {
                            ChatLoadingIndicator(processingStatus = processingStatus)
                        }
                    }

                    // 没有可用模型就发不了消息，放在消息后面，空会话时在顶部、有消息时贴着输入框
                    if (needsSetup) {
                        item(key = "QuickStartCard") {
                            QuickStartCard(modifier = Modifier.animateItem())
                        }
                    }

                    // 为了能正确滚动到这
                    item(SCROLL_BOTTOM_KEY) {
                        Spacer(
                            Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // 错误消息卡片
            ErrorCardsDisplay(
                errors = errors,
                onDismissError = onDismissError,
                onClearAllErrors = onClearAllErrors,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(5f)
            )

            // 完成选择
            ChatSelectionToolbar(
                state = selectionState,
                allIds = if (selectionState.selecting) conversation.messageNodes.map { it.id } else emptyList(),
                onConfirm = {
                    selectionState.selecting = false
                    if (conversation.messageNodes.any { it.id in selectedItems }) {
                        showExportSheet = true
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = -(48).dp),
            )

            // 导出对话框
            ChatExportSheet(
                visible = showExportSheet,
                onDismissRequest = {
                    showExportSheet = false
                    selectedItems.clear()
                },
                conversation = conversation,
                selectedMessages = if (showExportSheet) {
                    val ids = selectedItems.toHashSet()
                    conversation.messageNodes.mapNotNull { if (it.id in ids) it.currentMessage else null }
                } else {
                    emptyList()
                }
            )

            val captureProgress = LocalScrollCaptureInProgress.current

            // 消息快速跳转
            MessageJumper(
                show =
                isRecentScroll && !state.isScrollInProgress && settings.displaySetting.showMessageJumper &&
                    !captureProgress,
                onLeft = settings.displaySetting.messageJumperOnLeft,
                scope = scope,
                state = state,
                onBeforeScroll = { toBottom ->
                    if (toBottom) scrollAnchor.release() else scrollAnchor.onUserScroll()
                },
            )

            // Suggestion
            if (conversation.chatSuggestions.isNotEmpty() && !captureProgress) {
                ChatSuggestionsRow(
                    conversation = conversation,
                    onClickSuggestion = onClickSuggestion,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }
}

// 生成与后台压缩共用的进度行。
@Composable
private fun ChatLoadingIndicator(processingStatus: String?, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(RmSpace.Sm.value),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
    ) {
        ContainedLoadingIndicator(modifier = Modifier.size(28.dp))
        AnimatedVisibility(visible = processingStatus != null) {
            Text(
                text = processingStatus ?: "",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
