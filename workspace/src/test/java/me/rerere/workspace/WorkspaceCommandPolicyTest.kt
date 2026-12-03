package me.rerere.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 直连宿主机执行命令时的访问限制：环境变量不继承、路径不出工作区、提权命令被拒。
 */
class WorkspaceCommandPolicyTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private fun policy(): Pair<WorkspaceCommandPolicy, File> {
        val files = temporary.newFolder("files")
        val temp = temporary.newFolder("tmp")
        File(files, "notes").mkdirs()
        return WorkspaceCommandPolicy(listOf(files, temp)) to files
    }

    @Test
    fun environmentIsBuiltFromScratchInsteadOfInherited() {
        val (policy, files) = policy()
        val temp = File(files.parentFile, "tmp")
        val environment = policy.environment(home = files, temp = temp)

        // 只留下写死的一套，宿主进程的环境变量（密钥、代理、LD_PRELOAD）一个都进不去
        assertEquals(WorkspaceCommandPolicy.DEFAULT_PATH, environment["PATH"])
        assertEquals(files.absolutePath, environment["HOME"])
        assertEquals(temp.absolutePath, environment["TMPDIR"])
        assertEquals("C.UTF-8", environment["LANG"])
        assertTrue(environment.keys.none { it.startsWith("PROOT_") })
        assertTrue("LD_PRELOAD" !in environment)
        assertTrue("HTTPS_PROXY" !in environment)
    }

    @Test
    fun commandsInsideTheWorkspaceAreAllowed() {
        val (policy, files) = policy()
        listOf(
            "printf hello > command.txt && cat command.txt",
            "awk 'BEGIN { for (i = 0; i < 10; i++) printf \"a\" }'",
            "cat notes/today.md",
            "cat ${files.absolutePath}/notes/today.md",
            "ls /bin /usr/bin",
            "echo hi 2>/dev/null",
            "cat ./notes/../notes/today.md",
        ).forEach { command ->
            assertEquals(command, policy.requireAllowed(command, files))
        }
    }

    @Test
    fun absolutePathsOutsideTheWorkspaceAreDenied() {
        val (policy, files) = policy()
        val outside = temporary.newFolder("app-private")
        listOf(
            "cat /data/data/me.rerere.rikkahub/files/settings.json",
            "cat /etc/hosts",
            "ls ${outside.absolutePath}",
            "cp ${outside.absolutePath}/token .",
            "sh -c 'cat /sdcard/DCIM/a.jpg'",
        ).forEach { command ->
            val error = assertThrows(WorkspaceCommandDeniedException::class.java) {
                policy.requireAllowed(command, files)
            }
            assertTrue("$command -> ${error.message}", error.message!!.contains("outside the workspace"))
        }
    }

    @Test
    fun relativePathsThatEscapeTheWorkingDirectoryAreDenied() {
        val (policy, files) = policy()
        val nested = File(files, "notes").apply { mkdirs() }
        listOf(
            "cat ../../app_config.json",
            "cat ../../../../data/data/me.rerere.rikkahub/shared_prefs/x.xml",
            "cp ../../../outside.txt .",
        ).forEach { command ->
            val error = assertThrows(WorkspaceCommandDeniedException::class.java) {
                policy.requireAllowed(command, nested)
            }
            assertTrue("$command -> ${error.message}", error.message!!.contains("escapes the workspace"))
        }
        // 同一份命令在工作区根目录下仍然越界（../../ 只剩一级落不到根内）
        assertThrows(WorkspaceCommandDeniedException::class.java) {
            policy.requireAllowed("cat ../../secret", files)
        }
        // 工作区内部的相对父目录不算越界
        assertEquals("cat ../notes/today.md", policy.requireAllowed("cat ../notes/today.md", nested))
    }

    @Test
    fun privilegeChangingProgramsAreDenied() {
        val (policy, files) = policy()
        WorkspaceCommandPolicy.DENIED_PROGRAMS.forEach { program ->
            val error = assertThrows(WorkspaceCommandDeniedException::class.java) {
                policy.requireAllowed("$program id", files)
            }
            assertTrue("$program -> ${error.message}", error.message!!.contains("not allowed"))
        }
    }

    @Test
    fun workingDirectoryOutsideTheWorkspaceIsDenied() {
        val (policy, _) = policy()
        val outside = temporary.newFolder("outside")
        val error = assertThrows(WorkspaceCommandDeniedException::class.java) {
            policy.requireAllowed("ls", outside)
        }
        assertTrue(error.message!!.contains("outside the workspace"))
    }

    @Test
    fun nullByteAndBlankCommandsAreRejected() {
        val (policy, files) = policy()
        assertThrows(WorkspaceCommandDeniedException::class.java) {
            policy.requireAllowed("ls \u0000", files)
        }
        assertThrows(IllegalArgumentException::class.java) { policy.requireAllowed("   ", files) }
    }
}
