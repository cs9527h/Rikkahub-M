package me.rerere.rikkahub.data.ai.memory

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tools.MemoryToolNames
import me.rerere.rikkahub.data.ai.tools.buildMemoryTools
import me.rerere.rikkahub.data.ai.tools.buildProjectMemoryReadToolIfAvailable
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class ProjectMemoryReadToolTest {
    @Test
    fun projectReaderIsBoundToLiveAssignedWorkspaceAndCannotFallBack(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .openHelperFactory(RequerySQLiteOpenHelperFactory())
            .build()
        try {
            val memory = MemoryRepository(db.memoryDao())
            val workspaces = db.workspaceDao()
            val workspaceA = Uuid.random()
            val workspaceB = Uuid.random()
            val assistant = Assistant(id = Uuid.random(), workspaceId = workspaceA, enableMemory = true)
            val scopeA = MemoryScopes.projectScope(workspaceA)
            val scopeB = MemoryScopes.projectScope(workspaceB)
            val path = "/topics/note.md"
            val contentA = "Project A " + "a".repeat(90)
            val contentB = "Project B"
            for (id in listOf(workspaceA, workspaceB)) {
                workspaces.upsert(WorkspaceEntity(id.toString(), "Synthetic project", "root-$id", createdAt = 1, updatedAt = 1))
            }
            memory.writeFile(scopeA, path, contentA)
            memory.writeFile(scopeB, path, contentB)
            memory.writeFile(assistant.id.toString(), path, "Private note")
            memory.writeFile(MemoryRepository.GLOBAL_MEMORY_ID, path, "Global note")
            suspend fun tool(who: Assistant) = buildProjectMemoryReadToolIfAvailable(
                repository = memory,
                assistant = who,
                maxReadChars = 40,
                workspaceExists = { workspaces.getById(it.toString()) != null },
            )
            assertNull(tool(assistant.copy(enableMemory = false)))
            assertNull(tool(assistant.copy(useGlobalMemory = true)))
            assertNull(tool(assistant.copy(workspaceId = null)))
            assertNull(tool(assistant.copy(workspaceId = Uuid.random())))

            val a = checkNotNull(tool(assistant))
            val b = checkNotNull(tool(assistant.copy(workspaceId = workspaceB)))
            assertEquals(MemoryToolNames.PROJECT_READ, a.name)
            val first = a.read(path, workspaceIdentifier = workspaceB).getValue("files").jsonArray.single().jsonObject
            assertEquals(path, first.getValue("path").jsonPrimitive.content)
            assertEquals(contentA.take(40), first.getValue("content").jsonPrimitive.content)
            assertEquals("40", first.getValue("next_offset").jsonPrimitive.content)
            assertEquals(contentA.drop(40).take(40), a.contentAt(path, 40))
            assertEquals(contentB, b.contentAt(path))
            val invalid = a.read("../note.md")
            assertEquals(0, invalid.getValue("files").jsonArray.size)
            assertEquals("../note.md", invalid.getValue("not_found").jsonArray.single().jsonPrimitive.content)

            workspaces.deleteById(workspaceA.toString())
            assertNull(tool(assistant))
            val denied = a.read(path)
            assertTrue("error" in denied)
            assertFalse("files" in denied)
            assertEquals(contentB, b.contentAt(path))

            val privateTools = buildMemoryTools(memory, assistant.id.toString())
            assertFalse(privateTools.any { it.name == MemoryToolNames.PROJECT_READ })
            assertEquals("Private note", privateTools.first { it.name == MemoryToolNames.READ }.contentAt(path))
            val global = buildMemoryTools(memory, MemoryRepository.GLOBAL_MEMORY_ID).first { it.name == MemoryToolNames.READ }
            assertEquals("Global note", global.contentAt(path))
            assertEquals(contentA, memory.getFile(scopeA, path)?.content)
        } finally {
            db.close()
        }
    }

    private suspend fun Tool.read(path: String, offset: Int? = null, workspaceIdentifier: Uuid? = null): JsonObject {
        val output = execute(buildJsonObject {
            put("path", path)
            if (offset != null) put("offset", offset)
            if (workspaceIdentifier != null) put("workspace_id", workspaceIdentifier.toString())
        })
        return Json.parseToJsonElement((output.single() as UIMessagePart.Text).text).jsonObject
    }

    private suspend fun Tool.contentAt(path: String, offset: Int? = null): String =
        read(path, offset).getValue("files").jsonArray.single().jsonObject.getValue("content").jsonPrimitive.content
}
