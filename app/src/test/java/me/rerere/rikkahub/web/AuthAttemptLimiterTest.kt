package me.rerere.rikkahub.web

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-067：Web 口令接口的爆破限流。
 *
 * `/api/auth/token` 是唯一允许匿名写入的入口；`AuthAttemptLimiter` 是它唯一的防线，
 * 之前没有任何用例。这里用可注入时钟覆盖锁定阈值、成功清零、窗口过期和多来源清理，
 * 不启动 Ktor、不依赖 Android。
 */
class AuthAttemptLimiterTest {

    private var now = 0L

    private fun limiter(maxFailures: Int = 5, windowMillis: Long = 60_000L) =
        AuthAttemptLimiter(
            maxFailures = maxFailures,
            windowMillis = windowMillis,
            clock = { now },
        )

    @Test
    fun `blocks only after the configured number of failures`() {
        val limiter = limiter()
        repeat(4) { index ->
            limiter.recordFailure("192.168.1.9")
            assertFalse("第 ${index + 1} 次失败还不该锁定", limiter.isBlocked("192.168.1.9"))
        }
        limiter.recordFailure("192.168.1.9")
        assertTrue("第 5 次失败后必须锁定", limiter.isBlocked("192.168.1.9"))
    }

    @Test
    fun `successful login clears the failure history`() {
        val limiter = limiter()
        repeat(5) { limiter.recordFailure("10.0.0.2") }
        assertTrue(limiter.isBlocked("10.0.0.2"))

        limiter.clear("10.0.0.2")
        assertFalse("口令正确后必须解除锁定", limiter.isBlocked("10.0.0.2"))
        repeat(4) { limiter.recordFailure("10.0.0.2") }
        assertFalse("清零后重新从 1 计数", limiter.isBlocked("10.0.0.2"))
    }

    @Test
    fun `a blocked source cannot grow the failure queue without bound`() {
        val limiter = limiter()
        repeat(1_000) { limiter.recordFailure("10.0.0.6") }
        assertTrue(limiter.isBlocked("10.0.0.6"))
        assertTrue(
            "锁定后同一来源最多保留 5 条时间戳，脚本持续轰炸也不能把内存撑大",
            limiter.trackedFailureCount("10.0.0.6") <= 5,
        )
    }

    @Test
    fun `hammering during a lockout cannot extend it`() {
        val limiter = limiter(windowMillis = 60_000L)
        repeat(5) { limiter.recordFailure("10.0.0.7") }
        assertTrue(limiter.isBlocked("10.0.0.7"))

        // 锁定后脚本持续轰炸：这些失败不应把锁定窗口一直往后推
        now = 59_000L
        repeat(1_000) { limiter.recordFailure("10.0.0.7") }
        now = 61_000L
        assertFalse("轰炸结束后应按最初的失败窗口解锁，而不是被无限续期", limiter.isBlocked("10.0.0.7"))
    }

    @Test
    fun `failures expire after the sliding window`() {
        val limiter = limiter(windowMillis = 60_000L)
        repeat(5) { limiter.recordFailure("10.0.0.3") }
        assertTrue(limiter.isBlocked("10.0.0.3"))

        now = 60_001L
        assertFalse("窗口过期后应允许重新尝试", limiter.isBlocked("10.0.0.3"))
    }

    @Test
    fun `old failures do not count against a new attempt`() {
        val limiter = limiter(windowMillis = 60_000L)
        repeat(4) { limiter.recordFailure("10.0.0.4") }

        // 4 次旧失败全部滑出窗口，新的 1 次失败不足阈值
        now = 61_000L
        limiter.recordFailure("10.0.0.4")
        assertFalse(limiter.isBlocked("10.0.0.4"))
    }

    @Test
    fun `sweeping expired keys keeps other sources usable`() {
        val limiter = limiter(windowMillis = 60_000L)
        repeat(500) { index ->
            limiter.recordFailure("192.168.0.$index")
        }
        repeat(5) { limiter.recordFailure("10.0.0.5") }
        assertTrue(limiter.isBlocked("10.0.0.5"))

        now = 61_000L
        // 任一 key 的访问都会触发一次全表过期清理；清完后所有来源都应恢复
        assertFalse(limiter.isBlocked("10.0.0.5"))
        assertFalse(limiter.isBlocked("192.168.0.1"))
        repeat(4) { limiter.recordFailure("192.168.0.1") }
        assertFalse("清理后重新计数，不应沿用旧窗口的失败", limiter.isBlocked("192.168.0.1"))
    }
}
