package me.rerere.rikkahub.data.ai.memory

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tools.MemoryToolNames
import me.rerere.rikkahub.data.ai.tools.createChatMemoryTools
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.MemoryWriteResult
import me.rerere.rikkahub.data.repository.WorkspaceMemoryAccess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class ChatProjectMemoryToolTest {
    @Test
    fun existingProjectToolsAreRevokedWithoutRedirectingToAnotherLibrary() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .openHelperFactory(RequerySQLiteOpenHelperFactory()).build()
        try {
            val workspace = Uuid.random()
            val projectScope = MemoryScopes.projectScope(workspace)
            val assistant = Assistant(
                id = Uuid.random(), enableMemory = true, workspaceId = workspace, writeToProjectMemory = true,
            )
            val privateScope = assistant.id.toString()
            val globalScope = MemoryRepository.GLOBAL_MEMORY_ID
            val projectPath = "/topics/garden.md"
            val newPath = "/topics/new.md"
            val memories = MemoryRepository(db.memoryDao())
            val access = WorkspaceMemoryAccess(db.workspaceDao())
            db.workspaceDao().upsert(
                WorkspaceEntity(workspace.toString(), "Garden", "garden", createdAt = 1, updatedAt = 1),
            )
            assertTrue(memories.writeFile(privateScope, projectPath, "# Private notes.", "new") is MemoryWriteResult.Success)
            assertTrue(memories.writeFile(globalScope, projectPath, "# Global notes.", "new") is MemoryWriteResult.Success)
            val tools = createChatMemoryTools(assistant, memories, access)
            val read = tools.single { it.name == MemoryToolNames.READ }
            val write = tools.single { it.name == MemoryToolNames.WRITE }
            val explicitRead = tools.single { it.name == MemoryToolNames.PROJECT_READ }
            val readArgs = buildJsonObject { put("path", projectPath) }
            val newArgs = buildJsonObject {
                put("path", newPath)
                put("content", "# New project notes.")
                put("if_version", "new")
            }
            val seed = buildJsonObject {
                put("path", projectPath)
                put("content", "# Project notes.")
                put("if_version", "new")
            }
            assertFalse("error" in write.result(seed))
            val liveRead = read.result(readArgs).toString()
            assertTrue(liveRead.contains("# Project notes."))
            assertFalse(liveRead.contains("# Private notes."))
            assertFalse(liveRead.contains("# Global notes."))
            assertTrue(explicitRead.result(readArgs).toString().contains("# Project notes."))
            val livePrivateTools = createChatMemoryTools(assistant.copy(writeToProjectMemory = false), memories, access)
            assertTrue(livePrivateTools.single { it.name == MemoryToolNames.READ }.result(readArgs)
                .toString().contains("# Private notes."))
            val privateProjectRead = livePrivateTools.single { it.name == MemoryToolNames.PROJECT_READ }
            assertTrue(privateProjectRead.result(readArgs).toString().contains("# Project notes."))

            // The old tool instances still exist after workspace deletion.
            assertEquals(workspace.toString(), access.removeWorkspace(workspace.toString())?.id)
            assertTrue(createChatMemoryTools(assistant, memories, access).isEmpty())
            val revoked = read.result(readArgs)
            assertTrue("error" in revoked)
            assertFalse("files" in revoked)
            for (projectRead in listOf(explicitRead, privateProjectRead)) {
                val revokedProjectRead = projectRead.result(readArgs)
                assertTrue("error" in revokedProjectRead)
                assertFalse("files" in revokedProjectRead)
            }
            assertTrue("error" in write.result(newArgs))
            for (scope in listOf(projectScope, privateScope, globalScope)) {
                assertNull(memories.getFile(scope, newPath))
            }
            assertEquals("# Project notes.", memories.getFile(projectScope, projectPath)?.content)

            val privateTools = createChatMemoryTools(assistant.copy(writeToProjectMemory = false), memories, access)
            val globalTools = createChatMemoryTools(assistant.copy(useGlobalMemory = true), memories, access)
            assertTrue(privateTools.single { it.name == MemoryToolNames.READ }.result(readArgs)
                .toString().contains("# Private notes."))
            assertFalse(privateTools.any { it.name == MemoryToolNames.PROJECT_READ })
            assertFalse(globalTools.any { it.name == MemoryToolNames.PROJECT_READ })
            assertTrue(globalTools.single { it.name == MemoryToolNames.READ }.result(readArgs)
                .toString().contains("# Global notes."))
        } finally {
            db.close()
        }
    }

    @Test
    fun workspaceDeletionWaitsForInFlightBoundedAccess() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .openHelperFactory(RequerySQLiteOpenHelperFactory()).build()
        try {
            val workspace = Uuid.random().toString()
            val access = WorkspaceMemoryAccess(db.workspaceDao())
            db.workspaceDao().upsert(WorkspaceEntity(workspace, "Garden", "garden", createdAt = 1, updatedAt = 1))
            withTimeout(5_000) {
                val entered = CompletableDeferred<Unit>()
                val finish = CompletableDeferred<Unit>()
                val accessing = async {
                    access.whileLive(workspace) {
                        entered.complete(Unit)
                        finish.await()
                        // The row is still available during access, even with deletion queued.
                        access.isLive(workspace)
                    }
                }
                entered.await()
                val deleting = async(start = CoroutineStart.UNDISPATCHED) { access.removeWorkspace(workspace) }
                assertFalse(deleting.isCompleted)
                finish.complete(Unit)
                assertEquals(true, accessing.await())
                assertEquals(workspace, deleting.await()?.id)
                assertNull(access.whileLive<Unit>(workspace) { error("revoked operation started") })
            }
        } finally {
            db.close()
        }
    }

    private suspend fun Tool.result(args: JsonObject): JsonObject =
        Json.parseToJsonElement((execute(args).single() as UIMessagePart.Text).text).jsonObject
}
