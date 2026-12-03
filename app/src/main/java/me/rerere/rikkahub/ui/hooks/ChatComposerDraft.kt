package me.rerere.rikkahub.ui.hooks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.chat.ChatDraftSession

/** Binds one conversation's composer to its text-only draft for the ViewModel lifetime. */
@OptIn(FlowPreview::class)
internal class ChatComposerDraft(
    private val input: ChatInputState,
    private val session: ChatDraftSession,
) {
    fun restoreAndObserve(scope: CoroutineScope) {
        session.restoreInto(
            currentText = input.textContent.text.toString(),
            editing = input.isEditing(),
        )?.let(input::setMessageText)
        scope.launch {
            snapshotFlow { input.draftTextForPersistence() }
                .debounce(400)
                // A stop flush may have written a newer value while this emission was queued.
                .collect { persist(input.draftTextForPersistence()) }
        }
    }

    /** Save the newest input even if the owner closes within the debounce window. */
    fun flush() {
        persist(input.draftTextForPersistence())
    }

    fun flushBeforeStop() {
        session.persistBeforeStop(input.draftTextForPersistence())
    }

    // draftTextForPersistence already resolves the normal draft when editing a sent message.
    private fun persist(text: String) = session.persist(text, editing = false)
}


@Composable
internal fun FlushChatDraftOnStop(flush: () -> Unit) {
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { flush() }
}
