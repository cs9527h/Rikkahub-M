package me.rerere.rikkahub.ui.hooks

import androidx.compose.runtime.snapshotFlow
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
                .collect { text -> persist(text) }
        }
    }

    /** Save the newest input even if the owner closes within the debounce window. */
    fun flush() {
        persist(input.draftTextForPersistence())
    }

    // draftTextForPersistence already resolves the normal draft when editing a sent message.
    private fun persist(text: String) = session.persist(text, editing = false)
}
