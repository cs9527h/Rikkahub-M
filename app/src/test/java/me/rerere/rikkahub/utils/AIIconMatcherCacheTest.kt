package me.rerere.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * RM-006 / RM-064：模型图标缓存来自用户可配置的模型名称，必须是有界且线程安全的。
 */
class AIIconMatcherCacheTest {
    @Test
    fun `icon cache never exceeds its fixed upper bound`() {
        repeat(600) { index ->
            assertEquals("openai.svg", computeAIIconByName("gpt-$index"))
        }

        assertTrue(cachedAIIconCount() <= 256)
    }

    @Test
    fun `concurrent lookups stay bounded and do not corrupt the cache`() {
        val threads = 8
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        repeat(threads) { worker ->
            pool.execute {
                start.await()
                repeat(400) { index ->
                    computeAIIconByName("gemini-$worker-$index")
                }
                done.countDown()
            }
        }
        start.countDown()
        assertTrue(done.await(10, TimeUnit.SECONDS))
        pool.shutdownNow()

        assertTrue(cachedAIIconCount() <= 256)
    }
}
