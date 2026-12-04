package me.rerere.rikkahub.ui.pages.memory

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.memory.MemoryScopes
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.uuid.Uuid

class MemoryEditorRouteTest {
    @Test
    fun projectOpenAndCreateCarryIdentityEvenBeforeListObservation() = runBlocking {
        val fixture = Fixture()
        for (path in listOf(null, "/topics/garden.md")) {
            val route = resolveMemoryEditorRoute(fixture.scope, path, fixture.assistantId, fixture.access::liveTarget)
            assertEquals(Screen.MemoryFile(fixture.scope, path, fixture.assistantId), route)
        }
    }

    @Test
    fun deletedReassignedOrWrongProjectCannotOpenFromAnOldPage() = runBlocking {
        val fixture = Fixture()
        val path = "/topics/garden.md"
        val otherProjectId = Uuid.random()
        val otherScope = MemoryScopes.projectScope(otherProjectId)
        assertNull(resolveMemoryEditorRoute(otherScope, path, fixture.assistantId, fixture.access::liveTarget))
        assertNull(resolveMemoryEditorRoute(fixture.scope, path, Uuid.random().toString(), fixture.access::liveTarget))

        fixture.workspace = null
        assertNull(resolveMemoryEditorRoute(fixture.scope, path, fixture.assistantId, fixture.access::liveTarget))

        // A route may be requested while the visible page still displays the old workspace.
        fixture.workspace = fixture.originalWorkspace
        fixture.beforeWorkspaceResult = {
            fixture.assistants.value = listOf(fixture.assistant.copy(workspaceId = otherProjectId))
        }
        assertNull(resolveMemoryEditorRoute(fixture.scope, path, fixture.assistantId, fixture.access::liveTarget))
    }

    @Test
    fun privateAndGlobalKeepTheirOriginalRoutesWithoutProjectAuthorization() = runBlocking {
        val fixture = Fixture()
        val path = "/topics/private.md"
        for (scope in listOf(fixture.assistantId, MemoryRepository.GLOBAL_MEMORY_ID)) {
            val route = resolveMemoryEditorRoute(scope, path, fixture.assistantId) { _, _ ->
                error("Non-project routes must not run project membership lookup.")
            }
            assertEquals(Screen.MemoryFile(scope, path), route)
        }
    }

    private class Fixture {
        private val workspaceId = Uuid.random()
        val originalWorkspace = WorkspaceEntity(workspaceId.toString(), "Garden", "root", createdAt = 1, updatedAt = 1)
        val assistant = Assistant(id = Uuid.random(), workspaceId = workspaceId, writeToProjectMemory = true)
        val assistantId = assistant.id.toString()
        val scope = MemoryScopes.projectScope(workspaceId)
        val assistants = MutableStateFlow(listOf(assistant))
        var workspace: WorkspaceEntity? = originalWorkspace
        var beforeWorkspaceResult: () -> Unit = {}
        val access = ProjectMemoryAccess(
            assistants = assistants,
            currentAssistants = { assistants.value },
            // Keep the observed data empty: a deep link does not need to wait for this flow.
            workspaces = MutableStateFlow(emptyList()),
            getWorkspace = { id ->
                beforeWorkspaceResult()
                workspace?.takeIf { it.id == id }
            },
        )
    }
}
