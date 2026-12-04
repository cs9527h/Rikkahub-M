package me.rerere.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * #638：崩溃补报只允许两个固定码。
 *
 * 应用层拿不到可靠的 native 崩溃回调，靠堆栈文本猜 `CRASH_NATIVE` 会把普通异常误分类；
 * 这里锁住「OOM 与其它 Java 崩溃」两分类，避免以后为了好看加回假精度。
 */
class DiagnosticsCrashClassificationTest {

    @Test
    fun `out of memory is reported as oom`() {
        assertEquals(
            DiagnosticsMetrics.ErrorCode.OOM,
            pendingCrashCode(OutOfMemoryError("java heap space")),
        )
    }

    @Test
    fun `subclasses of out of memory are still oom`() {
        class NativeHeapExhausted : OutOfMemoryError("native")

        assertEquals(DiagnosticsMetrics.ErrorCode.OOM, pendingCrashCode(NativeHeapExhausted()))
    }

    @Test
    fun `ordinary crashes are reported as java crashes`() {
        assertEquals(
            DiagnosticsMetrics.ErrorCode.CRASH_JAVA,
            pendingCrashCode(IllegalStateException("boom")),
        )
        assertEquals(
            DiagnosticsMetrics.ErrorCode.CRASH_JAVA,
            pendingCrashCode(StackOverflowError()),
        )
    }
}
