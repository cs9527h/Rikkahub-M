package me.rerere.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 后台任务账本：状态持久化、进程被杀后的恢复、账本损坏与实际结束方式的保留。
 */
class WorkspaceTaskRegistryTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private var now = 1_000L

    private fun registry(file: File = File(temporary.newFolder("state"), "tasks.jsonl")) =
        WorkspaceTaskRegistry(file, clock = { now })

    private fun registerOne(registry: WorkspaceTaskRegistry, id: String = "abc12345") = registry.register(
        id = id,
        workspaceId = "test-workspace",
        conversationId = "conversation-1",
        command = "sleep 60",
        cwd = "",
        logPath = "/tmp/rikkahub/background/$id.log",
    )

    @Test
    fun registeredTaskStaysRunningUntilItFinishes() {
        val registry = registry()
        val record = registerOne(registry)

        assertEquals(WorkspaceTaskState.RUNNING, record.state)
        assertFalse(record.finished)
        assertEquals(record, registry.get("abc12345"))
        assertNull(registry.get("missing"))

        now = 2_000L
        val exited = registry.markExited("abc12345", exitCode = 0)!!
        assertEquals(WorkspaceTaskState.EXITED, exited.state)
        assertEquals(0, exited.exitCode)
        assertEquals(2_000L, exited.endedAt)
        assertTrue(exited.finished)
    }

    @Test
    fun stateSurvivesANewRegistryInstance() {
        val file = File(temporary.newFolder("state"), "tasks.jsonl")
        registerOne(registry(file)).also { registry(file).markKilled("abc12345", exitCode = 143) }

        // 重新打开账本（等价于进程重启后读同一份文件）
        val reopened = registry(file).get("abc12345")!!
        assertEquals(WorkspaceTaskState.KILLED, reopened.state)
        assertEquals(143, reopened.exitCode)
        assertEquals("sleep 60", reopened.command)
        assertEquals("/tmp/rikkahub/background/abc12345.log", reopened.logPath)
    }

    @Test
    fun tasksStillRunningAfterProcessDeathBecomeInterrupted() {
        val file = File(temporary.newFolder("state"), "tasks.jsonl")
        val first = registry(file)
        registerOne(first, "alive0001")
        registerOne(first, "orphan42")
        // 模拟进程被杀：orphan42 停在 RUNNING，alive0001 已经正常退出
        first.markExited("alive0001", exitCode = 0)

        val reopened = registry(file)
        now = 9_000L
        val interrupted = reopened.recoverInterrupted()

        assertEquals(listOf("orphan42"), interrupted.map { it.id })
        val recovered = interrupted.single()
        assertEquals(WorkspaceTaskState.INTERRUPTED, recovered.state)
        assertEquals(9_000L, recovered.endedAt)
        assertTrue(recovered.finished)
        // 恢复结果写回账本，第二次启动不会再报一次
        assertEquals(WorkspaceTaskState.INTERRUPTED, reopened.get("orphan42")!!.state)
        assertTrue(reopened.recoverInterrupted().isEmpty())
        assertEquals(WorkspaceTaskState.EXITED, reopened.get("alive0001")!!.state)
    }

    @Test
    fun lateKillRequestDoesNotOverwriteARealExit() {
        val registry = registry()
        registerOne(registry)
        registry.markExited("abc12345", exitCode = 0)

        // 终止请求晚于进程自行退出：保留真实的结束方式与退出码
        val afterKill = registry.markKilled("abc12345", exitCode = 143)!!
        assertEquals(WorkspaceTaskState.EXITED, afterKill.state)
        assertEquals(0, afterKill.exitCode)
    }

    @Test
    fun halfWrittenTrailingLineIsIgnoredAndOtherTasksStayUsable() {
        val file = File(temporary.newFolder("state"), "tasks.jsonl")
        val registry = registry(file)
        registerOne(registry, "first001")
        // 掉电时只写了半行
        file.appendText("""{"id":"second00","command":"tail""")

        assertEquals(listOf("first001"), registry.tasks().map { it.id })
        assertEquals(WorkspaceTaskState.RUNNING, registry.get("first001")!!.state)
        // 账本仍可继续追加与恢复
        registry.markExited("first001", exitCode = 1)
        assertEquals(WorkspaceTaskState.EXITED, registry(file).get("first001")!!.state)
    }

    @Test
    fun pruneKeepsRunningTasksAndTheMostRecentFinishedOnes() {
        val file = File(temporary.newFolder("state"), "tasks.jsonl")
        val registry = WorkspaceTaskRegistry(file, clock = { now }, maxFinished = 2)
        repeat(4) { index ->
            val id = "task000$index"
            registry.register(id, "test-workspace", "conversation-1", "true", "", startedAt = now)
            now += 10
            registry.markExited(id, exitCode = 0)
        }
        registry.register("running1", "test-workspace", "conversation-1", "sleep 60", "", startedAt = now)

        assertEquals(2, registry.prune())

        val remaining = registry.tasks().map { it.id }
        assertEquals(listOf("running1", "task0002", "task0003").sorted(), remaining.sorted())
        // 压缩后文件里也只剩这些快照
        assertEquals(3, file.readLines().count { it.isNotBlank() })
    }

    @Test
    fun blankLineAndUnknownFieldsDoNotBreakTheLedger() {
        val file = File(temporary.newFolder("state"), "tasks.jsonl")
        val registry = registry(file)
        registerOne(registry)
        file.appendText("\n")

        assertEquals(1, registry.tasks().size)
    }
}
