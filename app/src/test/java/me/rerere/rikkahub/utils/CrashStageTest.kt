package me.rerere.rikkahub.utils

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 崩溃阶段标记：安全模式要能区分「启动阶段崩溃」与「使用中崩溃」。
 *
 * 这条能力全部落在 SharedPreferences 上（崩溃发生在进程终止前），JVM 单测跑不动，
 * 沿用源码守门：写入必须带 uptime，清理必须连 uptime 一起清，读取必须早于清理。
 */
class CrashStageTest {

    private fun read(relative: String): String {
        val root = listOf(
            File("src/main/java"),
            File("app/src/main/java"),
            File("../app/src/main/java"),
        ).firstOrNull { it.isDirectory }
            ?: error("找不到 main 源码目录；当前目录=${File(".").absolutePath}")
        return File(root, relative).readText()
    }

    @Test
    fun `crash marker records process uptime`() {
        val source = read("me/rerere/rikkahub/utils/CrashHandler.kt")
        assertTrue(
            "markCrashed 必须写入崩溃时的进程运行时长",
            source.contains("putLong(KEY_CRASH_UPTIME, SystemClock.elapsedRealtime())"),
        )
        assertTrue(
            "clearCrashed 必须把 uptime 一起清掉，否则下次会把旧阶段当成本次崩溃",
            source.contains("remove(KEY_CRASH_UPTIME)"),
        )
    }

    @Test
    fun `safe mode reads stage before clearing crash state`() {
        val source = read("me/rerere/rikkahub/ui/activity/SafeModeActivity.kt")
        val readAt = source.indexOf("getCrashUptimeMillis(this)")
        val clearAt = source.indexOf("CrashHandler.clearCrashed(this)")
        assertTrue("找不到 uptime 读取", readAt >= 0)
        assertTrue("必须在 clearCrashed 之前读取阶段信息", clearAt > readAt)
    }
}
