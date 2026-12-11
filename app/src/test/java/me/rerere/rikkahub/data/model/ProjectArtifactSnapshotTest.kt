package me.rerere.rikkahub.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectArtifactSnapshotTest {
    @Test
    fun `source path rejects traversal and empty segments`() {
        assertTrue(ProjectArtifactSnapshot.isSafeSourcePath("docs/spec.md"))
        assertFalse(ProjectArtifactSnapshot.isSafeSourcePath("../secret"))
        assertFalse(ProjectArtifactSnapshot.isSafeSourcePath("docs//x.md"))
        assertFalse(ProjectArtifactSnapshot.isSafeSourcePath("/docs/./x.md"))
        assertFalse(ProjectArtifactSnapshot.isSafeSourcePath("docs\\x.md"))
        assertFalse(ProjectArtifactSnapshot.isSafeSourcePath("  "))
    }

    @Test
    fun `snapshot path stays under artifact directory and keeps safe extension`() {
        val path = ProjectArtifactSnapshot.snapshotPath("../../a1", 3, "docs/我的 规格.md")
        assertTrue(path.startsWith(".rikkahub/artifacts/"))
        assertFalse(path.contains(".."))
        assertTrue(path.endsWith(".md"))
    }

    @Test
    fun `sha256 and size use utf8 bytes`() {
        val text = "规格"
        assertEquals(6L, ProjectArtifactSnapshot.sizeBytes(text))
        assertEquals(64, ProjectArtifactSnapshot.sha256(text).length)
        assertEquals(ProjectArtifactSnapshot.sha256("abc"), ProjectArtifactSnapshot.sha256("abc"))
    }
}
