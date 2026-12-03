package me.rerere.rikkahub.data.ai.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspacePathGuardTest {
    @Test
    fun `kernel pseudo filesystems are refused`() {
        listOf(
            "/proc/self/environ",
            "/proc",
            "/sys/class/net",
            "/dev/block/by-name/userdata",
            "/proc/../proc/self/cmdline",
            "/workspace/../proc/self/environ",
            "//proc/self/environ",
        ).forEach { path ->
            val error = assertThrows(IllegalArgumentException::class.java) {
                requireWorkspaceFilePath(path)
            }
            assertTrue("$path should be refused", error.message!!.contains("pseudo filesystems"))
        }
    }

    @Test
    fun `files inside the workspace stay allowed`() {
        listOf(
            "/workspace/proc/notes.md",
            "/workspace/a/b.txt",
            "/tmp/proc.log",
            "/skills/proc/SKILL.md",
            "/proc-data/report.txt",
        ).forEach { path ->
            assertEquals(path, requireWorkspaceFilePath(path))
        }
    }

    @Test
    fun `escape out of a pseudo directory is normalized before the check`() {
        // /proc/../workspace 实际落在工作区, 不应该被误伤
        assertEquals("/proc/../workspace/a.txt", requireWorkspaceFilePath("/proc/../workspace/a.txt"))
    }
}
