package me.rerere.rikkahub.ui.pages.memory

import me.rerere.rikkahub.data.ai.memory.MemoryScopes
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class MemoryReextractTargetTest {
    @Test
    fun datePickerQueriesTheExactActiveScope() {
        val workspace = Uuid.random()
        val assistant = Assistant(id = Uuid.random(), workspaceId = workspace, writeToProjectMemory = true)
        val project = MemoryScopes.projectScope(workspace)
        assertEquals(project, MemoryReextractTarget(memoryCenterScope(assistant, null), assistant.id).sourceOwner)
        assertEquals(assistant.id.toString(),
            MemoryReextractTarget(memoryCenterScope(assistant, false), assistant.id).sourceOwner)
        assertEquals(assistant.id.toString(),
            MemoryReextractTarget(memoryCenterScope(assistant.copy(writeToProjectMemory = false), null), assistant.id)
                .sourceOwner)
        assertNull(MemoryReextractTarget(memoryCenterScope(assistant, true), assistant.id).sourceOwner)
        assertNull(MemoryReextractTarget(memoryCenterScope(assistant.copy(useGlobalMemory = true), null), assistant.id)
            .sourceOwner)
    }

    @Test
    fun pickerSelectionCannotBeReusedAfterScopeOrAssistantChanges() {
        val workspace = Uuid.random()
        val assistant = Assistant(id = Uuid.random(), workspaceId = workspace, writeToProjectMemory = true)
        val target = MemoryReextractTarget(MemoryScopes.projectScope(workspace), assistant.id)
        assertTrue(target.matches(memoryCenterScope(assistant, null), assistant.id))
        assertFalse(target.matches(memoryCenterScope(assistant, false), assistant.id))
        assertFalse(target.matches(memoryCenterScope(assistant.copy(workspaceId = Uuid.random()), null), assistant.id))
        assertFalse(target.matches(memoryCenterScope(assistant.copy(writeToProjectMemory = false), null), assistant.id))
        assertFalse(target.matches(target.scope, Uuid.random()))

        val globalTarget = MemoryReextractTarget(MemoryRepository.GLOBAL_MEMORY_ID, assistant.id)
        assertFalse(globalTarget.matches(MemoryRepository.GLOBAL_MEMORY_ID, Uuid.random()))
    }
}
