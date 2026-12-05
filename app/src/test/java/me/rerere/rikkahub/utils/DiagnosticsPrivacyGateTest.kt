package me.rerere.rikkahub.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 崩溃上报的隐私边界（源码级守门；相关路径依赖 Android 运行时，JVM 跑不动真实请求）。
 *
 * 2.1.0 安全模式「上传崩溃日志」返回 HTTP 400，根因是客户端把 `crash` / `crash_code`
 * 塞进了匿名诊断体：服务端 `rm-diag-1` 是白名单 + `extra="forbid"`，未知字段整批拒绝；
 * 安全模式里 metrics 往往还是空的，`metrics` 也有 min_length=1，于是 400。
 *
 * 正确做法不是放宽白名单，而是把崩溃报告改走「用户主动提交的反馈」通道：
 * 设备上先脱敏 → 反馈接口入库 → 管理员在现有后台可见 → 用户能在「我的反馈」删除。
 */
class DiagnosticsPrivacyGateTest {

    private val diagnostics: String by lazy { read("me/rerere/rikkahub/utils/Diagnostics.kt") }
    private val developerPage: String by lazy {
        read("me/rerere/rikkahub/ui/pages/setting/SettingDeveloperPage.kt")
    }
    private val safeMode: String by lazy {
        read("me/rerere/rikkahub/ui/activity/SafeModeActivity.kt")
    }
    private val crashHandler: String by lazy { read("me/rerere/rikkahub/utils/CrashHandler.kt") }
    private val uploader: String by lazy {
        read("me/rerere/rikkahub/data/feedback/CrashReportUploader.kt")
    }

    @Test
    fun `anonymous diagnostics payload never carries crash fields`() {
        assertFalse(
            "匿名诊断体是白名单协议，携带 crash 字段会被服务端整批 400",
            diagnostics.contains(".put(\"crash\"") || diagnostics.contains("crash_code"),
        )
        assertFalse(
            "uploadCrash 已删除：崩溃报告不能再复用 /v1/diagnostics",
            diagnostics.contains("fun uploadCrash("),
        )
    }

    @Test
    fun `crash report goes through the user visible feedback channel`() {
        assertTrue(
            "崩溃报告应提交为私密反馈，用户才能在「我的反馈」里查看/删除",
            uploader.contains("repository.submit(") &&
                uploader.contains("FeedbackCategory.BUG") &&
                uploader.contains("visibilityPublic = false"),
        )
        assertTrue(
            "安全模式必须使用新的上传器，而不是匿名诊断",
            safeMode.contains("CrashReportUploader(") && !safeMode.contains("Diagnostics.uploadCrash"),
        )
    }

    @Test
    fun `failed upload shows the reason and a retry entry`() {
        assertTrue("失败要展示服务端/网络给出的具体原因", safeMode.contains("CrashUploadState.Failed"))
        assertTrue("上传失败必须提供重试入口", safeMode.contains("Text(\"重试\")"))
        assertTrue("上传前要让用户看到将提交的脱敏内容", safeMode.contains("crashReport.body()"))
    }

    @Test
    fun `anonymous diagnostic upload still follows the opt-out gate`() {
        val body = functionBody(diagnostics, "suspend fun uploadNow(")
        val gateAt = body.indexOf("canUploadManually(")
        val sendAt = body.indexOf("send(context.applicationContext")
        assertTrue("手动诊断上传必须先过 canUploadManually", gateAt >= 0 && sendAt > gateAt)
        assertTrue("门禁要看匿名统计主开关", body.contains("Telemetry.isCollectionAllowed(context)"))
    }

    @Test
    fun `crash stage distinguishes startup from runtime`() {
        assertTrue(
            "崩溃时要把阶段写进本机记录",
            crashHandler.contains("Diagnostics.isAwaitingFirstContentDraw()") &&
                crashHandler.contains("CrashStage.STARTUP") &&
                crashHandler.contains("CrashStage.RUNTIME"),
        )
        assertTrue(
            "安全模式按阶段给不同提示",
            safeMode.contains("CrashStage.RUNTIME") &&
                safeMode.contains("R.string.safe_mode_description_runtime"),
        )
    }

    @Test
    fun `deleting reported statistics also clears pending crashes`() {
        val deleteAt = developerPage.indexOf("Telemetry.deleteAll(context)")
        val clearAt = developerPage.indexOf("Diagnostics.clearPendingCrashes(context)")
        assertTrue("找不到删除入口", deleteAt >= 0)
        assertTrue("删除已上报数据后必须清本地 pending_crash_*", clearAt > deleteAt)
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
