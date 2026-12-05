package me.rerere.rikkahub.utils

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「关掉即停 / 删除即清」的两条遗漏路径。
 *
 * 1. 安全模式的手动崩溃上传（`uploadCrash`）曾经绕过 `canUploadManually`：用户关掉匿名统计后，
 *    后台请求确实停了，但安全模式里点一次「上传崩溃日志」仍会把版本、ABI、崩溃指纹发出去；
 * 2. 「删除已上报的统计数据」只清了服务端与 telemetry prefs，本地 `pending_crash_*` 还在，
 *    下一次崩溃会把这些已删除的计数重新补报。
 *
 * 两处都依赖 Android 运行时（OkHttp/SharedPreferences），JVM 单测跑不动，沿用
 * [DiagnosticsCrashOptOutTest] 的源码级守门方式钉住不变量。
 */
class DiagnosticsPrivacyGateTest {

    private val diagnostics: String by lazy { read("me/rerere/rikkahub/utils/Diagnostics.kt") }

    private val developerPage: String by lazy {
        read("me/rerere/rikkahub/ui/pages/setting/SettingDeveloperPage.kt")
    }

    @Test
    fun `manual crash upload shares the same opt-out gate as diagnostic upload`() {
        val body = functionBody(diagnostics, "suspend fun uploadCrash(")
        val gateAt = body.indexOf("canUploadManually(")
        val sendAt = body.indexOf("sendPayload(")
        assertTrue(
            "uploadCrash 必须先过 canUploadManually，否则关掉统计后手动入口仍在网络上报",
            gateAt >= 0 && sendAt > gateAt,
        )
        assertTrue(
            "门禁要同时看统计主开关，不能只看是否点了按钮",
            body.contains("Telemetry.isCollectionAllowed(context)"),
        )
    }

    @Test
    fun `deleting reported statistics also clears pending crashes`() {
        val deleteAt = developerPage.indexOf("Telemetry.deleteAll(context)")
        val clearAt = developerPage.indexOf("Diagnostics.clearPendingCrashes(context)")
        assertTrue("找不到删除入口", deleteAt >= 0)
        assertTrue(
            "删除已上报数据后必须清本地 pending_crash_*，否则下次崩溃会补报已删除的计数",
            clearAt > deleteAt,
        )
        assertTrue(
            "清理入口必须真的 remove pending_crash_* 键",
            functionBody(diagnostics, "private fun clearPendingCrashes(")
                .contains("remove(pendingCrashKey(code))"),
        )
    }

    private fun read(relative: String): String {
        val root = listOf(
            File("src/main/java"),
            File("app/src/main/java"),
            File("../app/src/main/java"),
        ).firstOrNull { it.isDirectory }
            ?: error("找不到 main 源码目录；当前目录=${File(".").absolutePath}")
        return File(root, relative).readText()
    }

    private fun functionBody(source: String, signature: String): String {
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
