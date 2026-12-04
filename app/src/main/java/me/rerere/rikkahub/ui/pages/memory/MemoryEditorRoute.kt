package me.rerere.rikkahub.ui.pages.memory

import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.memory.MemoryScopes

/** A project editor needs the selected live member; private/global routes keep their existing shape. */
internal suspend fun resolveMemoryEditorRoute(
    scope: String,
    path: String?,
    assistantId: String,
    canOpenProject: suspend (scope: String, assistantId: String) -> Boolean,
): Screen.MemoryFile? {
    if (!scope.startsWith(MemoryScopes.PROJECT_PREFIX)) return Screen.MemoryFile(scope, path)
    if (!canOpenProject(scope, assistantId)) return null
    return Screen.MemoryFile(scope, path, assistantId)
}
