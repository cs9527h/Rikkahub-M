package me.rerere.rikkahub.data.repository

import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.data.model.ProjectArtifactSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectArtifactRepositoryTest {
    private class FakeStorage : ProjectArtifactStorage {
        val files = mutableMapOf<String, String>()

        override suspend fun readText(workspaceId: String, path: String): String =
            files[path] ?: error("File does not exist: $path")

        override suspend fun writeText(workspaceId: String, path: String, text: String, overwrite: Boolean) {
            if (!overwrite) check(path !in files) { "File already exists: $path" }
            files[path] = text
        }
    }

    @Test
    fun restorePreservesUnregisteredEditBeforeWritingOldSnapshot() = runTest {
        val storage = FakeStorage()
        storage.writeText("w", "docs/spec.md", "v1", overwrite = true)
        val repository = ProjectArtifactRepository(storage)
        val board = repository.create("w", "规格", "docs/spec.md")
        val artifact = board.artifacts.single()

        storage.writeText("w", "docs/spec.md", "v2", overwrite = true)
        repository.createVersion("w", artifact.id)

        // 用户手工改了源文件，但还没有登记新版本
        storage.writeText("w", "docs/spec.md", "user-edit", overwrite = true)
        val restored = repository.restoreVersion("w", artifact.id, 1)

        assertEquals("v1", storage.readText("w", "docs/spec.md"))
        val versions = restored.find(artifact.id)!!.versions
        assertEquals(listOf(1, 2, 3, 4), versions.map { it.version })
        assertEquals(ProjectArtifactSnapshot.sha256("user-edit"), versions.first { it.version == 3 }.sha256)
        assertEquals(ProjectArtifactSnapshot.sha256("v1"), versions.first { it.version == 4 }.sha256)
    }

    @Test
    fun createRecordsOptionalSourceTask() = runTest {
        val storage = FakeStorage()
        storage.writeText("w", "docs/spec.md", "v1", overwrite = true)
        val repository = ProjectArtifactRepository(storage)
        val artifact = repository.create("w", "规格", "docs/spec.md", "  task-1  ").artifacts.single()
        assertEquals("task-1", artifact.sourceTaskId)
        assertEquals("docs/spec.md", artifact.sourcePath)
    }

    @Test
    fun restoreUsesLatestSnapshotContentAndKeepsHistory() = runTest {
        val storage = FakeStorage()
        storage.writeText("w", "docs/readme.md", "first", overwrite = true)
        val repository = ProjectArtifactRepository(storage)
        val artifact = repository.create("w", "说明", "docs/readme.md").artifacts.single()

        storage.writeText("w", "docs/readme.md", "second", overwrite = true)
        repository.createVersion("w", artifact.id)

        val restored = repository.restoreVersion("w", artifact.id, 2)
        assertEquals("second", storage.readText("w", "docs/readme.md"))
        assertEquals(listOf(1, 2, 3), restored.find(artifact.id)!!.versions.map { it.version })
    }
}
