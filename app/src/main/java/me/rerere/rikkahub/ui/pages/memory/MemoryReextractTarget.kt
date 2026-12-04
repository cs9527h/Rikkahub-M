package me.rerere.rikkahub.ui.pages.memory

import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.memoryId
import kotlin.uuid.Uuid

/** Shared by the displayed scope and the immediate preflight against current settings. */
internal fun memoryCenterScope(assistant: Assistant, globalPreference: Boolean?): String =
    when (globalPreference) {
        true -> MemoryRepository.GLOBAL_MEMORY_ID
        false -> assistant.id.toString()
        null -> assistant.memoryId
    }

/** Keep the history-source filter and eventual destination paired across picker suspension. */
internal data class MemoryReextractTarget(val scope: String, val assistantId: Uuid) {
    val sourceOwner: String? get() = scope.takeUnless { it == MemoryRepository.GLOBAL_MEMORY_ID }

    fun matches(currentScope: String, currentAssistantId: Uuid): Boolean =
        scope == currentScope && assistantId == currentAssistantId
}
