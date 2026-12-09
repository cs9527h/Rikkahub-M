package me.rerere.workspace

import org.junit.Assert.assertEquals
import org.junit.Test

class WorkspaceFileQueryTest {
    private val entries = listOf(
        WorkspaceFileEntry("docs/spec.md", "spec.md", false, 120, 1),
        WorkspaceFileEntry("docs/spec-old.md", "spec-old.md", false, 80, 1),
        WorkspaceFileEntry("src", "src", true, 0, 1),
    )

    @Test
    fun blankQueryKeepsAllEntries() {
        assertEquals(entries, WorkspaceFileQuery.filter(entries, "  "))
    }

    @Test
    fun filterMatchesNameAndPathCaseInsensitively() {
        assertEquals(listOf(entries[0], entries[1]), WorkspaceFileQuery.filter(entries, "SPEC"))
        assertEquals(listOf(entries[1]), WorkspaceFileQuery.filter(entries, "old"))
        assertEquals(listOf(entries[2]), WorkspaceFileQuery.filter(entries, "SRC"))
    }

    @Test
    fun totalSizeSumsFilesAndDirectoriesWithoutOverflow() {
        assertEquals(200L, WorkspaceFileQuery.totalSizeBytes(entries))
    }
}
