package me.rerere.rikkahub.data.files

import me.rerere.rikkahub.data.db.entity.ManagedFileEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ManagedFolderRepairTest {
    private val folder = "upload"

    private fun entry(id: Int, name: String) = ManagedFileEntity(
        id = id.toLong(),
        folder = folder,
        relativePath = "$folder/$name",
        displayName = name,
        mimeType = "text/plain",
        sizeBytes = 0,
        createdAt = 0,
        updatedAt = 0,
    )

    @Test
    fun tenThousandAlreadyIndexedFilesNeedNoPointLookupsOrWrites() {
        val names = (1..10_000).map { "file-$it.txt" }
        val disk = names.map(::File)
        val indexed = names.mapIndexed(::entry)

        val plan = planManagedFolderRepair(folder, disk, indexed)

        assertTrue(plan.unindexedFiles.isEmpty())
        assertTrue(plan.staleEntries.isEmpty())
    }

    @Test
    fun onlyDiskAndIndexDifferencesRequireFreshChecks() {
        val missingFromIndex = File("new.txt")
        val missingFromDisk = entry(2, "gone.txt")
        val plan = planManagedFolderRepair(
            folder,
            listOf(File("known.txt"), missingFromIndex),
            listOf(entry(1, "known.txt"), missingFromDisk),
        )

        assertEquals(listOf(missingFromIndex), plan.unindexedFiles)
        assertEquals(listOf(missingFromDisk), plan.staleEntries)
    }
}
