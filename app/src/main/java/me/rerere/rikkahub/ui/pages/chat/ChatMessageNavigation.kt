package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.MessageNode
import kotlin.uuid.Uuid

/** Resolves a stable message node against the same loaded array that drives the LazyColumn. */
@Composable
internal fun ChatMessageNavigation(
    targetId: Uuid?,
    conversation: Conversation,
    window: ChatMessageWindowState,
    listState: LazyListState,
    loadFullHistory: suspend () -> Unit,
    onTargetResolved: (MessageNode) -> Unit = {},
    onComplete: () -> Unit,
) {
    val resolveTarget by rememberUpdatedState(onTargetResolved)
    val complete by rememberUpdatedState(onComplete)
    val nodes = conversation.messageNodes
    LaunchedEffect(targetId, conversation.id, nodes.size, conversation.historyStart, conversation.historyComplete) {
        if (targetId == null || nodes.isEmpty()) return@LaunchedEffect
        val arrayIndex = nodes.indexOfFirst { it.id == targetId }
        if (arrayIndex < 0) {
            if (!conversation.historyComplete) {
                // The refill changes the backing array. Keep the target pending until it is resolved
                // against that array, even if the repository returns before the next composition.
                loadFullHistory()
            } else {
                complete()
            }
            return@LaunchedEffect
        }
        val listIndex = window.jumpTarget(arrayIndex, nodes.size) ?: return@LaunchedEffect
        // Applies to the next measure of the new slice, overriding Compose's old first-visible key.
        listState.requestScrollToItem(listIndex)
        resolveTarget(nodes[arrayIndex])
        complete()
    }
}
