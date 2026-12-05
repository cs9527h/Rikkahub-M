package me.rerere.rikkahub.utils

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 崩溃阶段标记：安全模式要能区分「启动阶段崩溃」与「使用中崩溃」。
 *
 * 崩溃发生在进程终止前，JVM 单测跑不动 SharedPreferences，沿用源码守门：
 * 写入必须带阶段，读取必须先于清理，清理必须把阶段一起清掉。
 */
class CrashStageMarkerTest {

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
    fun `crash marker records stage before process dies`() {
        val source = read("me/rerere/rikkahub/utils/CrashHandler.kt")
        assertTrue(
            "markCrashed 必须写入崩溃阶段",
            source.contains("putString(KEY_STAGE, stage.wire)"),
        )
        assertTrue(
            "阶段判定必须发生在崩溃现场，而不是安全模式启动后猜",
            source.contains("Diagnostics.isAwaitingFirstContentDraw()"),
        )
        assertTrue(
            "clearCrashed 必须把阶段一起清掉，否则下次会把旧阶段当成本次崩溃",
            source.contains("remove(KEY_STAGE)"),
        )
    }

    @Test
    fun `safe mode reads record before clearing crash state`() {
        val source = read("me/rerere/rikkahub/ui/activity/SafeModeActivity.kt")
        val readAt = source.indexOf("CrashHandler.getRecord(this)")
        val clearAt = source.indexOf("CrashHandler.clearCrashed(this)")
        assertTrue("找不到崩溃记录读取", readAt >= 0)
        assertTrue("必须在 clearCrashed 之前读取阶段信息", clearAt > readAt)
    }
}
