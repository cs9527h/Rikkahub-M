package me.rerere.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 真实起进程验证直连宿主机的限制：越界命令被拒、命令的工作目录与 HOME 落在工作区内、
 * 环境变量不继承宿主进程；以及工作区根目录名的白名单。
 */
class HostShellIsolationTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private fun manager(): WorkspaceManager =
        WorkspaceManager(baseDir = temporary.newFolder("workspaces"))

    @Test
    fun commandOutsideTheWorkspaceIsDeniedWithoutRunning() {
        val manager = manager()
        val root = "test-workspace"
        manager.ensureWorkspace(root)
        val outside = temporary.newFolder("app-private")
        File(outside, "secret.txt").writeText("token")

        val result = manager.executeCommand(root, "cat ${outside.absolutePath}/secret.txt")

        assertEquals(HostShellRunner.EXIT_DENIED, result.exitCode)
        assertEquals("", result.stdout)
        assertTrue(result.stderr.contains("outside the workspace"))
        assertFalse(result.timedOut)
    }

    @Test
    fun relativeEscapeIsDenied() {
        val manager = manager()
        val root = "test-workspace"
        manager.ensureWorkspace(root)
        File(manager.filesDir(root), "nested").mkdirs()

        val result = manager.executeCommand(root, "cat ../../../../etc/hosts", cwd = "nested")

        assertEquals(HostShellRunner.EXIT_DENIED, result.exitCode)
        assertTrue(result.stderr.contains("escapes the workspace"))
    }

    @Test
    fun commandRunsWithWorkspaceWorkingDirectoryAndPinnedEnvironment() {
        val manager = manager()
        val root = "test-workspace"
        manager.ensureWorkspace(root)

        val result = manager.executeCommand(
            root,
            "pwd; printf 'home=%s\n' \"\$HOME\"; printf 'path=%s\n' \"\$PATH\"; printf 'proxy=%s\n' \"\${HTTPS_PROXY:-none}\"",
        )

        assertEquals(result.stderr, 0, result.exitCode)
        val lines = result.stdout.trim().lines()
        // pwd 可能带软链前缀（macOS /var -> /private/var），按结尾比
        assertTrue(lines[0], lines[0].endsWith(manager.filesDir(root).name))
        assertTrue(lines[1], lines[1].contains("home=${manager.filesDir(root).absolutePath}"))
        assertTrue(lines[2], lines[2].contains("path=${WorkspaceCommandPolicy.DEFAULT_PATH}"))
        // 宿主进程里就算有代理，也不会传进命令
        assertEquals("proxy=none", lines[3])
    }

    @Test
    fun privilegedProgramsAreDenied() {
        val manager = manager()
        val root = "test-workspace"
        manager.ensureWorkspace(root)

        val result = manager.executeCommand(root, "sudo id")
        assertEquals(HostShellRunner.EXIT_DENIED, result.exitCode)
        assertTrue(result.stderr.contains("not allowed"))
    }

    @Test
    fun workingDirectoryOutsideTheWorkspaceIsRejectedBeforeRunning() {
        val manager = manager()
        val root = "test-workspace"
        manager.ensureWorkspace(root)

        assertThrows(IllegalArgumentException::class.java) {
            manager.executeCommand(root, "ls", cwd = "../../")
        }
        assertThrows(IllegalArgumentException::class.java) {
            manager.executeCommand(root, "ls", cwd = "/")
        }
    }

    @Test
    fun backgroundCommandAlsoRequiresAWorkingDirectoryInsideTheWorkspace() {
        val manager = WorkspaceManager(
            baseDir = temporary.newFolder("workspaces"),
            shellRunner = ProotShellRunner(temporary.newFolder("native")),
        )
        val root = "test-workspace"
        manager.ensureWorkspace(root)

        assertThrows(IllegalArgumentException::class.java) {
            manager.startBackgroundCommand(root, "sleep 1", cwd = "../..", id = "abc")
        }
    }

    @Test
    fun reservedRootNamesCannotEscapeTheWorkspaceBaseDirectory() {
        val baseDir = temporary.newFolder("workspaces")
        val manager = WorkspaceManager(baseDir)

        listOf(".", "..", "a/../..", "with space", "").forEach { root ->
            assertThrows("root=[$root]", IllegalArgumentException::class.java) {
                manager.workspaceDir(root)
            }
        }
        // 普通名字仍然可用，且落在 baseDir 内
        val dir = manager.workspaceDir("test-workspace")
        assertEquals(baseDir.canonicalFile, dir.parentFile?.canonicalFile)
    }
}
