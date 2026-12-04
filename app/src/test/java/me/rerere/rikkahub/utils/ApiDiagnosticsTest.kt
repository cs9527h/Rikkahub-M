package me.rerere.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * #638 生成速度换算。
 *
 * 错误分类已收敛到 [DiagnosticsChatMetrics.classify] 一处（用例见 DiagnosticsChatMetricsTest），
 * 这里只保留这个纯换算函数的边界。
 */
class ApiDiagnosticsTest {
    @Test
    fun `tokens per second is bounded and ignores empty samples`() {
        assertEquals(0, ApiDiagnostics.tokensPerSecond(0, 1_000))
        assertEquals(0, ApiDiagnostics.tokensPerSecond(10, 0))
        assertEquals(20, ApiDiagnostics.tokensPerSecond(20, 1_000))
        assertEquals(200, ApiDiagnostics.tokensPerSecond(100, 500))
        assertEquals(100_000, ApiDiagnostics.tokensPerSecond(100_000, 1))
    }
}
