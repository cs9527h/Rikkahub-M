package me.rerere.rikkahub.data.model

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectArtifactBoardTest {
    private fun version(v: Int, path: String = "docs/spec.md") = ProjectArtifactVersion(
        version = v,
        sourcePath = path,
        snapshotPath = ".rikkahub/artifacts/a1/v$v.md",
        sha256 = "hash$v",
        sizeBytes = v.toLong(),
        createdAt = v.toLong(),
    )

    @Test
    fun `artifact normalizes paths and orders versions`() {
        val artifact = ProjectArtifact(
            id = "a1",
            title = "  规格  ",
            sourcePath = " /docs/spec.md ",
            versions = listOf(version(2), version(1)),
        ).normalized()
        assertEquals("规格", artifact.title)
        assertEquals("docs/spec.md", artifact.sourcePath)
        assertEquals(listOf(1, 2), artifact.versions.map { it.version })
        assertEquals(2, artifact.latestVersion?.version)
    }

    @Test
    fun `board upsert remove and next version`() {
        val artifact = ProjectArtifact(id = "a1", title = "规格", sourcePath = "docs/spec.md", versions = listOf(version(1)))
        val board = ProjectArtifactBoard().upsert(artifact)
        assertEquals(1, board.artifacts.size)
        assertEquals(2, board.nextVersion("a1"))
        assertEquals(1, board.nextVersion("missing"))
        val edited = board.upsert(artifact.copy(title = "新规格"))
        assertEquals("新规格", edited.find("a1")?.title)
        assertTrue(edited.remove("a1").artifacts.isEmpty())
    }

    @Test
    fun `json round trip keeps content hashes`() {
        val board = ProjectArtifactBoard().upsert(
            ProjectArtifact(id = "a1", title = "规格", sourcePath = "docs/spec.md", versions = listOf(version(1)))
        )
        val decoded = JsonInstant.decodeFromString<ProjectArtifactBoard>(JsonInstant.encodeToString(board))
        assertEquals(board, decoded)
        assertEquals("hash1", decoded.find("a1")?.latestVersion?.sha256)
        assertNull(decoded.find("missing"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `blank source path is rejected`() {
        ProjectArtifactBoard().upsert(ProjectArtifact(title = "规格", sourcePath = "   "))
    }
}
