package me.rerere.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * RM-006 / RM-064：全局缓存必须有硬上限，不能只靠定期过期。
 */
class SimpleCacheTest {
    @Test
    fun `maximum size evicts entries instead of growing without bound`() {
        val cache = SimpleCache.builder<String, Int>()
            .expireAfterWrite(1, TimeUnit.HOURS)
            .maximumSize(10)
            .build()

        repeat(100) { cache.put("key-$it", it) }

        assertEquals(10, cache.size())
    }

    @Test
    fun `expired entries are not returned`() {
        val cache = SimpleCache.builder<String, Int>()
            .expireAfterWrite(1, TimeUnit.MILLISECONDS)
            .maximumSize(4)
            .build()

        cache.put("key", 1)
        Thread.sleep(5)

        assertNull(cache.getIfPresent("key"))
    }

    @Test
    fun `concurrent writes stay within the configured ceiling`() {
        val cache = SimpleCache.builder<String, Int>()
            .expireAfterWrite(1, TimeUnit.HOURS)
            .maximumSize(32)
            .build()
        val threads = 8
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        repeat(threads) { worker ->
            pool.execute {
                start.await()
                repeat(200) { index -> cache.put("$worker-$index", index) }
                done.countDown()
            }
        }
        start.countDown()
        assertTrue(done.await(10, TimeUnit.SECONDS))
        pool.shutdownNow()

        assertTrue(cache.size() <= 32)
    }
}
