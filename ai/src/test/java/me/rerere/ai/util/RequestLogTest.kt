package me.rerere.ai.util

import me.rerere.ai.BuildConfig
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 上游 3f9d0d1a 让发布版不再把响应体写进 logcat，但那条提交本身没有测试。
 *
 * 生产门控跟随 [BuildConfig.DEBUG]，debug 单测里恒为 true，无法直接观察发布版分支；
 * 这里退而锁住门控真正要保证的性质：门关掉时连日志文本都不构造，更不能写日志。
 */
class RequestLogTest {

    @After
    fun resetGate() {
        ResponseContentLogGate.isEnabled = { BuildConfig.DEBUG }
    }

    @Test
    fun `response content is not built when the gate is off`() {
        ResponseContentLogGate.isEnabled = { false }
        var built = false

        logResponseContent("ai-test") {
            built = true
            "assistant: 这是不该被记录的对话正文"
        }

        assertFalse("门关掉时连日志文本都不能构造", built)
    }

    @Test
    fun `response content is built when the gate is on`() {
        ResponseContentLogGate.isEnabled = { true }
        var built = false

        logResponseContent("ai-test") {
            built = true
            "assistant: ok"
        }

        assertTrue("门打开时才构造日志文本", built)
    }
}
