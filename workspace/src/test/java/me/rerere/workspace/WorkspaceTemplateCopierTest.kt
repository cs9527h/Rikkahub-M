package me.rerere.workspace

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.io.path.readText
import kotlin.io.path.writeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class WorkspaceTemplateCopierTest {
    @Test
    fun copiesProjectFilesAndMetadataWithoutTouchingOutsideTree() {
        val root = Files.createTempDirectory("rm-template-copy")
        try {
            val source = root.resolve("source").createDirectories()
            source.resolve("notes").createDirectories()
            source.resolve("notes/today.md").writeText("# today")
            source.resolve(".rikkahub/project-tasks.json").apply {
                parent.createDirectories()
                writeText("{\"version\":1,\"tasks\":[]}")
            }
            val target = root.resolve("target")
            val result = WorkspaceTemplateCopier.copyFiles(source, target)
            assertEquals(2, result.files)
            assertEquals(2, result.directories)
            assertEquals("# today", target.resolve("notes/today.md").readText())
            assertTrue(target.resolve(".rikkahub/project-tasks.json").toFile().isFile)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun refusesExistingDestinationAndSymlinks() {
        val root = Files.createTempDirectory("rm-template-guard")
        try {
            val source = root.resolve("source").createDirectories()
            source.resolve("a.txt").writeText("a")
            val target = root.resolve("target").createDirectories()
            assertThrows(IllegalArgumentException::class.java) {
                WorkspaceTemplateCopier.copyFiles(source, target)
            }

            val linkSource = root.resolve("link-source").createDirectories()
            val outside = root.resolve("outside.txt").createFile().also { it.writeText("secret") }
            Files.createSymbolicLink(linkSource.resolve("escape.txt"), outside)
            assertThrows(WorkspaceTemplateCopier.UnsafeTemplateEntryException::class.java) {
                WorkspaceTemplateCopier.copyFiles(linkSource, root.resolve("link-target"))
            }
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
