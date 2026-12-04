package me.rerere.rikkahub.data.ai.memory

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.MemoryWriteResult
import me.rerere.rikkahub.ui.pages.memory.MemoryFileState
import me.rerere.rikkahub.ui.pages.memory.MemoryFileVM
import me.rerere.rikkahub.ui.pages.memory.ProjectMemoryAccess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class ProjectMemoryLibraryTest {
    @Test
    fun projectEditorWritesOnlyTheAssignedLiveLibraryAndRecallRespectsTheBoundary() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .openHelperFactory(RequerySQLiteOpenHelperFactory()).build()
        // AppDatabase 不是 java.io.Closeable，`use { }` 无法收尾；用 try/finally 关闭内存库。
        try {
                val projectA = Uuid.random()
                val projectB = Uuid.random()
                val assistantA = Assistant(id = Uuid.random(), workspaceId = projectA, enableMemory = true)
                val assistantB = Assistant(id = Uuid.random(), workspaceId = projectB, enableMemory = true)
                val assistants = MutableStateFlow(listOf(assistantA, assistantB))
                val workspaces = db.workspaceDao()
                for (id in listOf(projectA, projectB)) {
                    workspaces.upsert(WorkspaceEntity(id.toString(), "Project $id", "root-$id", createdAt = 1, updatedAt = 1))
                }
                val target = MemoryScopes.projectScope(projectA)
                val other = MemoryScopes.projectScope(projectB)
                val access = ProjectMemoryAccess(assistants, { assistants.value }, workspaces.listFlow(), workspaces::getById)
                val memories = MemoryRepository(db.memoryDao())
                val main = MemoryFileVM(target, null, memories, db.historyMemoryDao(), assistantA.id.toString(), access)
                val forged = MemoryFileVM(target, null, memories, db.historyMemoryDao(), assistantB.id.toString(), access)
                val missingRoute = MemoryFileVM(target, null, memories, db.historyMemoryDao())
                val path = "/projects/observatory.md"
                val marker = "observatory aperture configuration"
                val edit = MemoryFileVM(target, path, memories, db.historyMemoryDao(), assistantA.id.toString(), access)
                val lookup = object : MemoryRecallStore {
                    override suspend fun search(scope: String, query: String): RecallResult =
                        memories.searchRecallWithDiagnostics(scope, query)

                    override suspend fun file(scope: String, path: String): MemoryFile? = memories.getFile(scope, path)
                }
                suspend fun result(action: ((MemoryWriteResult) -> Unit) -> Unit): MemoryWriteResult {
                    val done = CompletableDeferred<MemoryWriteResult>()
                    action { done.complete(it) }
                    return withTimeout(5_000) { done.await() }
                }
                try {
                    withTimeout(5_000) { main.canOpen.first { it == true } }
                    assertTrue(result { main.create(path, "# $marker\nSynthetic A.", it) } is MemoryWriteResult.Success)
                    val first = withTimeout(5_000) { edit.state.first { it is MemoryFileState.Loaded } } as MemoryFileState.Loaded
                    assertTrue(result { edit.save("# $marker\nSynthetic A updated.", first.file.version, it) } is MemoryWriteResult.Success)
                    assertTrue(result { edit.save("stale edit", first.file.version, it) } is MemoryWriteResult.Conflict)
                    for (scope in listOf(other, assistantA.id.toString(), assistantB.id.toString(), MemoryRepository.GLOBAL_MEMORY_ID)) {
                        assertNull(memories.getFile(scope, path))
                    }

                    assertTrue(buildRecallInjection(assistantA, marker, false, lookup)?.prompt?.contains("Synthetic A updated.") == true)
                    assertFalse(buildRecallInjection(assistantB, marker, false, lookup)?.prompt.orEmpty().contains("Synthetic A"))
                    assertFalse(buildRecallInjection(assistantA.copy(workspaceId = null), marker, false, lookup)?.prompt.orEmpty().contains("Synthetic A"))

                    assertTrue(result { forged.create("/projects/forged.md", "Do not save.", it) } is MemoryWriteResult.Rejected)
                    assertTrue(result { missingRoute.create("/projects/forged.md", "Do not save.", it) } is MemoryWriteResult.Rejected)
                    assertNull(memories.getFile(target, "/projects/forged.md"))
                    assertTrue(result { edit.delete(it) } is MemoryWriteResult.Success)
                    assertNull(memories.getFile(target, path))
                    assertTrue(memories.restoreFile(target, path) is MemoryWriteResult.Success)

                    // Reassignment must revoke the old, already opened editor.
                    assistants.value = listOf(assistantA.copy(workspaceId = projectB), assistantB)
                    assertTrue(result { edit.delete(it) } is MemoryWriteResult.Rejected)
                    assertEquals("# $marker\nSynthetic A updated.", memories.getFile(target, path)?.content)

                    // A stale setting after workspace removal cannot reopen the project or save to another library.
                    assistants.value = listOf(assistantA, assistantB)
                    workspaces.deleteById(projectA.toString())
                    withTimeout(5_000) { main.canOpen.first { it == false } }
                    assertTrue(result { main.create("/projects/removed.md", "Do not save.", it) } is MemoryWriteResult.Rejected)
                    assertNull(memories.getFile(target, "/projects/removed.md"))
                    assertNull(memories.getFile(other, "/projects/removed.md"))
                    assertNull(memories.getFile(assistantA.id.toString(), "/projects/removed.md"))
                    assertNull(memories.getFile(MemoryRepository.GLOBAL_MEMORY_ID, "/projects/removed.md"))
                } finally {
                    listOf(main, forged, missingRoute, edit).forEach { it.viewModelScope.cancel() }
                }
        } finally {
            db.close()
        }
    }
}
