package me.rerere.rikkahub.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * RM-006：实时通知节流状态必须有界，且节流语义不变。
 *
 * 旧实现是 `ConcurrentHashMap<Uuid, Long>`，只有完成通知时才 remove：聊过的会话越多，
 * 常驻条目越多。这里验证封顶后仍然「窗口内不重复发、窗口外照常发」。
 */
class LiveUpdateNotificationThrottleTest {
    @Test
    fun `throttle keeps the one second window behaviour`() {
        var now = 10_000L
        val throttle = LiveUpdateNotificationThrottle(
            windowMillis = 1_000,
            maxEntries = 16,
            clock = { now },
        )
        val conversation = Uuid.random()
        assertTrue(throttle.tryAcquire(conversation))
        assertFalse("窗口内不得重复发送", throttle.tryAcquire(conversation))

        now += 999
        assertFalse(throttle.tryAcquire(conversation))

        now += 1
        assertTrue("超过窗口后必须恢复发送", throttle.tryAcquire(conversation))

        throttle.forget(conversation)
        assertTrue("完成通知后同一会话可以立刻再发", throttle.tryAcquire(conversation))
    }

    @Test
    fun `state stays bounded across thousands of conversations`() {
        val throttle = LiveUpdateNotificationThrottle(
            windowMillis = 1_000,
            maxEntries = 32,
            clock = { 0L },
        )
        repeat(5_000) {
            assertTrue(throttle.tryAcquire(Uuid.random()))
            assertTrue("条目数必须封顶", throttle.size() <= 32)
        }
        assertEquals(32, throttle.size())
    }

    @Test
    fun `evicted conversation is throttled no longer, not blocked forever`() {
        var now = 0L
        val throttle = LiveUpdateNotificationThrottle(
            windowMillis = 1_000,
            maxEntries = 2,
            clock = { now },
        )
        val first = Uuid.random()
        assertTrue(throttle.tryAcquire(first))
        // 挤掉 first 的两条记录
        throttle.tryAcquire(Uuid.random())
        throttle.tryAcquire(Uuid.random())
        assertEquals(2, throttle.size())
        // 被淘汰后即使窗口还没过去也能再发，通知不会被内存上限永久吞掉
        assertTrue(throttle.tryAcquire(first))
    }
}
