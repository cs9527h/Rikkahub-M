package me.rerere.rikkahub.utils

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 关机即停：用户关掉技术诊断后，本机不能再留下新的崩溃计数。
 *
 * 这是 #638 的隐私承诺里唯一无法用 JVM 单测直接跑的一条——`recordPendingCrash` 依赖
 * `SharedPreferences`，而崩溃只发生在进程终结时。这里用源码级守门把两条不变量钉住：
 *
 * 1. 写 `pending_crash_*` 之前必须检查开关（`isEnabled` 早退），否则关闭期间攒下的计数
 *    会在重新打开时被当成「刚发生」上传；
 * 2. 关掉开关的那条路径必须清掉已有的 `pending_crash_*`，兑现「关闭即清队列」。
 */
class DiagnosticsCrashOptOutTest {

    private val source: String by lazy {
        val root = listOf(
            File("src/main/java"),
            File("app/src/main/java"),
            File("../app/src/main/java"),
        ).firstOrNull { it.isDirectory }
            ?: error("找不到 main 源码目录；当前目录=${File(".").absolutePath}")
        File(root, "me/rerere/rikkahub/utils/Diagnostics.kt").readText()
    }

    @Test
    fun `pending crash is not written while diagnostics are off`() {
        val body = functionBody("fun recordPendingCrash(")
        assertTrue(
            "recordPendingCrash 必须先检查 isEnabled，否则关闭期间仍会攒崩溃计数",
            body.contains("if (!shouldRecordCrash(isEnabled(context), Telemetry.isCollectionAllowed(context))) return"),
        )
        val guardAt = body.indexOf("if (!shouldRecordCrash(")
        val firstWriteAt = body.indexOf("store.edit")
        assertTrue("开关检查必须在写 prefs 之前", guardAt >= 0 && firstWriteAt > guardAt)
    }

    @Test
    fun `turning diagnostics off clears pending crashes`() {
        val refresh = functionBody("private fun refreshCollection(")
        assertTrue(
            "关闭开关时必须清掉 pending_crash_*，与「关闭即清队列」一致",
            refresh.contains("clearPendingCrashes("),
        )
        val clear = functionBody("private fun clearPendingCrashes(")
        assertTrue(
            "清理实现必须真的 remove 掉待补报键",
            clear.contains("remove(pendingCrashKey(code))"),
        )
    }

    @Test
    fun `drain clears the same keys it reports`() {
        val drain = functionBody("private fun drainPendingCrashes(")
        // 上报与清理都走 pendingCrashKey，避免「报了却没删」或「删了没报」只改一半。
        assertTrue(drain.contains("pendingCrashKey(code)"))
        assertTrue(drain.contains("clearPendingCrashes(store)"))
    }

    /** 按大括号配对截出函数体，避免整文件里别的同名片段造成假阳性。 */
    private fun functionBody(signature: String): String {
        val start = source.indexOf(signature)
        check(start >= 0) { "源码里找不到 $signature" }
        val open = source.indexOf('{', start)
        check(open > start) { "$signature 后面没有函数体" }
        var depth = 0
        for (index in open until source.length) {
            when (source[index]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(open, index + 1)
                }
            }
        }
        error("$signature 的大括号没有闭合")
    }
}
