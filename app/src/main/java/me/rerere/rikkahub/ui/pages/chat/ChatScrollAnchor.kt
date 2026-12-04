package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import me.rerere.ai.core.MessageRole
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.ui.hooks.ChatComposerInsetDelta
import me.rerere.rikkahub.ui.hooks.rememberChatComposerInsets
import kotlin.uuid.Uuid

/** 置顶时用户消息最多露出这么高（从消息底部往上算）；更长的部分滚到视口上方，屏幕留给回复。 */
internal val AnchorPeekHeight = 120.dp

/** UI-only scroll state; conversation messages still come exclusively from ConversationSession. */
@Stable
class ChatScrollAnchorState {
    var nodeId: Uuid? by mutableStateOf(null)
        private set
    internal var scrollRequest by mutableIntStateOf(0)
        private set
    internal var pendingAnchorRequest = 0
        private set
    internal var pinned by mutableStateOf(false)
        private set
    internal var selfScrolling = false
        private set
    private var waitingForNewUserMessage by mutableStateOf(false)
    private var lastUserNodeIdBeforeSend: Uuid? = null

    /** 锚点消息自身量到的高度（不含分组间距、加载行与补的空白）；还没量到时为 0。 */
    internal var anchorMessageHeight by mutableIntStateOf(0)

    // 消息窗口化后，列表下标和会话全量下标不再相同；坐标换算复用窗口产出的同一份快照，
    // 锚点不再自己保存 start/offset 拷贝，避免换数组时两份坐标漂移。
    private var coordinates by mutableStateOf(ChatWindowCoordinates.Empty)

    internal fun updateWindow(coordinates: ChatWindowCoordinates) {
        this.coordinates = coordinates
    }

    /** 数组下标 → 当前 LazyColumn 行号；不在窗口内返回 -1。 */
    internal fun arrayToLazy(arrayIndex: Int): Int = coordinates.arrayToLazy(arrayIndex)

    // Also guards initial bottom positioning when the first message is sent before history/header layout finishes.
    internal val hasScrollTarget: Boolean get() = waitingForNewUserMessage || nodeId != null
    internal val autoFollow: Boolean get() = !hasScrollTarget
    internal val awaitingUserMessage: Boolean get() = waitingForNewUserMessage
    internal val hasActiveAnchorRequest: Boolean get() = nodeId != null && pendingAnchorRequest == scrollRequest

    fun anchorNextUserMessage(nodes: List<MessageNode>) {
        waitingForNewUserMessage = true
        lastUserNodeIdBeforeSend = nodes.lastOrNull { it.isAnchorable() }?.id
    }

    fun anchorTurnOf(nodes: List<MessageNode>, messageId: Uuid) {
        val index = nodes.indexOfFirst { it.currentMessage.id == messageId }
        if (index < 0) return
        val userIndex = (index downTo 0).firstOrNull { nodes[it].isAnchorable() } ?: return
        waitingForNewUserMessage = false
        anchorTo(nodes[userIndex].id)
    }

    internal fun onMessagesChanged(nodes: List<MessageNode>) {
        if (nodeId != null && nodes.none { it.id == nodeId && it.isAnchorable() }) release()
        if (!waitingForNewUserMessage) return
        val lastUser = nodes.lastOrNull { it.isAnchorable() } ?: return
        if (lastUser.id != lastUserNodeIdBeforeSend) {
            waitingForNewUserMessage = false
            anchorTo(lastUser.id)
        }
    }

    private fun anchorTo(id: Uuid) {
        // 同一条消息再次置顶时尺寸回调不会再来，保留之前量到的高度；换锚点则清零，避免拿旧高度算偏移。
        if (id != nodeId) anchorMessageHeight = 0
        nodeId = id
        pinned = false
        scrollRequest++
        pendingAnchorRequest = scrollRequest
    }

    /** Dragging cancels a pending animation's right to pin, but retains padding to avoid a reading jump. */
    internal fun onUserScroll() {
        // A queued send may not have entered history yet; a drag still cancels its future jump.
        waitingForNewUserMessage = false
        pinned = false
        scrollRequest++
    }

    /** Explicit navigation (especially return-to-bottom) removes padding and restores ordinary follow mode. */
    fun release() {
        waitingForNewUserMessage = false
        nodeId = null
        pinned = false
        scrollRequest++
    }

    internal fun beginScroll(request: Int): Boolean {
        if (request != scrollRequest || nodeId == null) return false
        selfScrolling = true
        return true
    }

    internal fun finishScroll(request: Int, completed: Boolean) {
        selfScrolling = false
        if (request == scrollRequest && completed && nodeId != null) pinned = true
    }
}

private fun MessageNode.isAnchorable(): Boolean = currentMessage.let {
    it.role == MessageRole.USER && !it.isNoticeOnly && !it.isContextCheckpoint
}

/**
 * Follow changes to the same obstruction that pads the composer. While pinned, its measured
 * space resizes instead; never move the pinned message or replay skipped frames after release.
 */
@Composable
internal fun ChatScrollAnchorState.ImeAutoScroller(
    listState: LazyListState,
    composerInsets: WindowInsets = rememberChatComposerInsets(),
) {
    val density = LocalDensity.current
    LaunchedEffect(this, listState, composerInsets, density) {
        val insetDelta = ChatComposerInsetDelta()
        snapshotFlow { composerInsets.getBottom(density) }.collect { bottomInset ->
            val delta = insetDelta.update(bottomInset, compensate = !pinned && !selfScrolling && !awaitingUserMessage)
            if (delta != 0) {
                // A user scroll can reject or cancel this Default-priority mutation. Isolate
                // mutation cancellation from the observer, and never replay the consumed delta.
                coroutineScope {
                    launch(start = CoroutineStart.UNDISPATCHED) { listState.scrollBy(delta.toFloat()) }.join()
                }
            }
        }
    }
}

/** Last item supplies the missing viewport height in its own measure pass, never a one-frame-late spacer. */
@Composable
internal fun ChatScrollAnchorState.rememberLastNodeMinHeight(
    listState: LazyListState,
    nodes: List<MessageNode>,
    bottomKey: Any,
): IntState {
    val minHeight = remember(this, listState) { mutableIntStateOf(0) }
    val currentNodes by rememberUpdatedState(nodes)
    val anchorIndex by remember(this) {
        derivedStateOf { nodeId?.let { id -> arrayToLazy(currentNodes.indexOfFirst { it.id == id }) } ?: -1 }
    }
    val lastNodeIndex by remember { derivedStateOf { arrayToLazy(currentNodes.lastIndex) } }

    LaunchedEffect(nodes) { onMessagesChanged(nodes) }

    // Only a real pointer drag interrupts a pin; keyboard compensation is programmatic too.
    LaunchedEffect(listState, this) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) onUserScroll()
        }
    }

    // Non-anchor programmatic scrolling (volume keys) releases the pin as well.
    LaunchedEffect(listState, this) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling && !selfScrolling && pinned) onUserScroll()
        }
    }

    val peekPx = with(LocalDensity.current) { AnchorPeekHeight.roundToPx() }

    val request = scrollRequest
    LaunchedEffect(request, anchorIndex, listState) {
        // onUserScroll/release invalidate the running request without initiating a new animation.
        if (request == 0 || nodeId == null || pinned || !hasScrollTarget) return@LaunchedEffect
        if (request != pendingAnchorRequest) return@LaunchedEffect
        withFrameNanos {}
        withFrameNanos {}
        val index = anchorIndex
        if (index < 0 || !beginScroll(request)) return@LaunchedEffect
        var completed = false
        try {
            // 锚点可能原本不在屏幕上，这时还没量到它自身的高度；先按当前已知偏移滚过去，量到再补一段。
            val before = chatAnchorOffset(anchorMessageHeight, peekPx)
            listState.animateScrollToItem(index, before)
            withFrameNanos {}
            val offset = chatAnchorOffset(anchorMessageHeight, peekPx)
            if (offset != before || listState.firstVisibleItemIndex != index) {
                listState.animateScrollToItem(index, offset)
            }
            completed = true
        } finally {
            finishScroll(request, completed)
        }
    }

    LaunchedEffect(listState, this, peekPx) {
        snapshotFlow {
            AnchorLayout(
                info = listState.layoutInfo,
                anchorIndex = anchorIndex,
                lastNodeIndex = lastNodeIndex,
                anchorOffset = chatAnchorOffset(anchorMessageHeight, peekPx),
            )
        }.collect { layout ->
            val (info, index, lastIndex, offset) = layout
            if (index < 0 || lastIndex < index) {
                minHeight.intValue = 0
                return@collect
            }
            val height = info.lastNodeMinHeight(index, lastIndex, bottomKey, offset) ?: return@collect
            minHeight.intValue = height
            // Removing the loading line, collapsing reasoning and window/header resizes must not push the anchor down.
            // 长消息按偏移滚到「只露 peek 高度」，所以落点判断也用 -offset 而不是 0。
            if (pinned && !listState.isScrollInProgress) {
                val anchor = info.visibleItemsInfo.firstOrNull { it.index == index && it.key == nodeId }
                val bottomVisible = info.visibleItemsInfo.any { it.key == bottomKey }
                if (anchor != null && bottomVisible && anchor.offset != -offset) {
                    listState.requestScrollToItem(index, offset)
                }
            }
        }
    }
    return minHeight
}

/**
 * 加了偏移之后的落点：锚点消息的顶部被滚出 [offset] 像素，屏幕上留下它底部 [AnchorPeekHeight] 的高度。
 * 消息比 peek 矮时偏移 0，行为与置顶完全相同。
 */
internal fun chatAnchorOffset(anchorMessageHeight: Int, peekPx: Int): Int =
    (anchorMessageHeight - peekPx).coerceAtLeast(0)

/** 挂在置顶节点的消息本身上（不含分组间距与加载行），量出它有多高。 */
internal fun Modifier.chatAnchorMessage(state: ChatScrollAnchorState): Modifier =
    onSizeChanged { state.anchorMessageHeight = it.height }

private data class AnchorLayout(
    val info: LazyListLayoutInfo,
    val anchorIndex: Int,
    val lastNodeIndex: Int,
    val anchorOffset: Int,
)

internal fun Modifier.chatAnchorMinHeight(minHeight: IntState): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val height = maxOf(placeable.height, minHeight.intValue).coerceIn(constraints.minHeight, constraints.maxHeight)
    layout(placeable.width, height) { placeable.place(0, 0) }
}

private fun LazyListLayoutInfo.lastNodeMinHeight(
    anchorIndex: Int,
    lastNodeIndex: Int,
    bottomKey: Any,
    anchorOffset: Int,
): Int? {
    val items = visibleItemsInfo
    if (items.isEmpty()) return null
    // 锚点上方被滚出去的 anchorOffset 也要补回来，否则长消息贴着顶部、回复被挤出屏幕。
    val neededHeight = (viewportSize.height - beforeContentPadding - afterContentPadding + anchorOffset).coerceAtLeast(0)
    if (anchorIndex > items.last().index) return neededHeight
    // If an endpoint is offscreen the content is already longer than a viewport; keep the previous minimum.
    val anchor = items.firstOrNull { it.index == anchorIndex } ?: return null
    val last = items.firstOrNull { it.index == lastNodeIndex } ?: return null
    val bottom = items.lastOrNull { it.key == bottomKey }
    val otherHeight = if (bottom != null) {
        bottom.offset + bottom.size - anchor.offset - last.size
    } else {
        last.offset - anchor.offset
    }
    return chatAnchorLastNodeMinHeight(neededHeight, otherHeight)
}

internal fun chatAnchorLastNodeMinHeight(visibleHeight: Int, otherHeight: Int): Int =
    (visibleHeight.coerceAtLeast(0) - otherHeight).coerceAtLeast(0)
