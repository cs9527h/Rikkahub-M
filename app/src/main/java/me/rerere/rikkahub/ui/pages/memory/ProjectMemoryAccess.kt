package me.rerere.rikkahub.ui.pages.memory

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import me.rerere.rikkahub.data.ai.memory.MemoryScopes
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.WorkspaceRepository

/** An explicit workspace library selected by one of its assigned assistants. */
internal data class ProjectMemoryTarget(val scope: String, val assistantId: String, val name: String)

internal class ProjectMemoryAccess(
    private val assistants: Flow<List<Assistant>>,
    private val currentAssistants: () -> List<Assistant>,
    private val workspaces: Flow<List<WorkspaceEntity>>,
    private val getWorkspace: suspend (String) -> WorkspaceEntity?,
) {
    constructor(settings: SettingsStore, workspace: WorkspaceRepository) : this(
        assistants = settings.settingsFlow.map { it.assistants },
        currentAssistants = { settings.settingsFlow.value.assistants },
        workspaces = workspace.listFlow(),
        getWorkspace = workspace::getById,
    )

    fun observeProject(selectedAssistant: Flow<Assistant?>): Flow<ProjectMemoryTarget?> =
        combine(selectedAssistant, workspaces) { assistant, available -> projectTarget(assistant, available) }

    fun observeAccess(scope: String, assistantId: String): Flow<Boolean> =
        combine(assistants, workspaces) { current, available ->
            projectTarget(current.firstOrNull { it.id.toString() == assistantId }, available)?.scope == scope
        }

    /** Check current membership and live workspace on every action, not just at screen entry. */
    suspend fun canAccess(scope: String, assistantId: String): Boolean =
        liveTarget(scope, assistantId) != null

    /** Returns the current owner/identity pair; safe to resolve before the first list emission. */
    suspend fun liveTarget(scope: String, assistantId: String): ProjectMemoryTarget? {
        fun assignedWorkspace() = currentAssistants()
            .firstOrNull { it.id.toString() == assistantId }
            ?.workspaceId
            ?.takeIf { MemoryScopes.projectScope(it) == scope }

        val workspaceId = assignedWorkspace() ?: return null
        val workspace = getWorkspace(workspaceId.toString()) ?: return null
        if (workspace.id != workspaceId.toString() || assignedWorkspace() != workspaceId) return null
        return ProjectMemoryTarget(scope, assistantId, workspace.name)
    }
}

private fun projectTarget(assistant: Assistant?, workspaces: List<WorkspaceEntity>): ProjectMemoryTarget? {
    val member = assistant ?: return null
    val workspaceId = member.workspaceId ?: return null
    val workspace = workspaces.firstOrNull { it.id == workspaceId.toString() } ?: return null
    return ProjectMemoryTarget(MemoryScopes.projectScope(workspaceId), member.id.toString(), workspace.name)
}

/** Internal denial reason mapped to the localized missing-project message by the editor. */
internal const val PROJECT_MEMORY_UNAVAILABLE = "Project memory is no longer available."
