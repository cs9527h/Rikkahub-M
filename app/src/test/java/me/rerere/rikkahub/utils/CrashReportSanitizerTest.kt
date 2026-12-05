package me.rerere.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 崩溃报告脱敏：能排障，但不把用户内容/路径带出设备。
 */
class CrashReportSanitizerTest {

    private val raw = """
        Thread: pool-3-thread-1
        java.lang.IllegalArgumentException: Key "FB-20261205-ABCDEF" was already used. If you are using LazyColumn please provide a unique key.
        	at androidx.compose.foundation.lazy.layout.LazyLayoutKeyIndexMap${'$'}DefaultKeyIndexMap.getIndex(Unknown Source:2)
        	at me.rerere.rikkahub.ui.pages.feedback.FeedbackCenterPageKt${'$'}FeedbackCenterPage${'$'}2.invoke(FeedbackCenterPage.kt:220)
        	at me.rerere.rikkahub.data.feedback.FeedbackRepository.publicFeed(FeedbackRepository.kt:114)
        	at java.lang.Thread.run(Thread.java:1012)
        Caused by: java.lang.IllegalStateException: open failed: /data/user/0/me.rerere.rikkahub/files/secret.txt
    """.trimIndent()

    @Test
    fun `drops thread path and long quoted user content but keeps app frames`() {
        val stack = CrashReportSanitizer.sanitizeStack(raw)
        assertFalse("线程名不上报", stack.contains("pool-3-thread-1"))
        assertFalse("绝对路径不上报", stack.contains("/data/user"))
        assertFalse("长引号内容（可能是编号/文件名）不上报", stack.contains("FB-20261205-ABCDEF"))
        assertTrue("异常类型要保留", stack.contains("java.lang.IllegalArgumentException"))
        assertTrue("异常 message 的语义要保留", stack.contains("was already used"))
        assertTrue("应用栈帧要保留文件与行号", stack.contains("FeedbackCenterPage.kt:220"))
        assertTrue(stack.contains("FeedbackRepository.publicFeed"))
        assertTrue("Caused by 只留类型", stack.contains("Caused by: java.lang.IllegalStateException"))
        assertFalse("Caused by 的 message 不上报", stack.contains("secret.txt"))
    }

    @Test
    fun `email and url in a message are removed`() {
        val stack = CrashReportSanitizer.sanitizeStack(
            """
            java.lang.IllegalStateException: failed for user@example.com at https://example.com/a?b=1
            	at me.rerere.rikkahub.Main.run(Main.kt:9)
            """.trimIndent(),
        )
        assertFalse(stack.contains("user@example.com"))
        assertFalse(stack.contains("https://example.com"))
        assertTrue(stack.contains("Main.kt:9"))
    }

    @Test
    fun `fingerprint ignores messages and is stable for the same frames`() {
        val a = report(raw)
        val b = report(raw.replace("FB-20261205-ABCDEF", "another-key"))
        assertEquals(a.fingerprint, b.fingerprint)
        assertTrue(a.fingerprint.matches(Regex("[0-9a-f]{16}")))
    }

    @Test
    fun `stack and body stay inside server limits`() {
        val huge = buildString {
            appendLine("java.lang.RuntimeException: boom")
            repeat(400) { appendLine("\tat me.rerere.rikkahub.Big.run(Big.kt:$it)") }
        }
        val built = report(huge)
        assertTrue(built.sanitizedStack.length <= 2_600)
        assertTrue(built.body().length <= CrashReport.MAX_BODY_CHARS)
        assertTrue(built.title().length <= 80)
    }

    @Test
    fun `stage is carried into title and body`() {
        val built = report(raw, stage = CrashStage.RUNTIME)
        assertTrue(built.title().contains("运行期间"))
        assertTrue(built.body().contains("崩溃阶段：运行期间"))
        assertTrue(built.body().contains("Android SDK 34"))
    }

    private fun report(text: String, stage: CrashStage = CrashStage.STARTUP): CrashReport =
        CrashReportSanitizer.build(
            raw = text,
            stage = stage,
            appVersion = "2.1.0",
            versionCode = 91,
            sdkMajor = 34,
            abi = "arm64-v8a",
        )
}
