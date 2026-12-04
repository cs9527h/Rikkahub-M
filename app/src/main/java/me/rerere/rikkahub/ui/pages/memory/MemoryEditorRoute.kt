package me.rerere.rikkahub.ui.pages.memory

import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.memory.MemoryScopes

/** All Memory Center entries preserve the original scope and carry an owner for project routes. */
internal suspend fun resolveMemoryEditorRoute(
    scope: String,
    path: String?,
    assistantId: String,
    liveProject: suspend (scope: String, assistantId: String) -> ProjectMemoryTarget?,
): Screen.MemoryFile? {
    if (!scope.startsWith(MemoryScopes.PROJECT_PREFIX)) return Screen.MemoryFile(scope, path)

    val target = liveProject(scope, assistantId)
        ?.takeIf { it.scope == scope && it.assistantId == assistantId }
        ?: return null
    return Screen.MemoryFile(target.scope, path, target.assistantId)
}
