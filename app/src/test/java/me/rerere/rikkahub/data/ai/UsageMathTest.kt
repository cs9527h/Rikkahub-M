package me.rerere.rikkahub.data.ai

import me.rerere.ai.core.TokenUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-014：缓存命中率与上下文占用的口径测试。
 *
 * 这两个数字在旧界面里都被叫成「百分比」，但回答的是不同问题：
 * - 命中率只跟输入有关：缓存读取 ÷（缓存读取 + 未命中输入）；
 * - 上下文占用跟整轮有关：prompt + completion ÷ 模型窗口。
 *
 * 单测把两个公式、缓存写入的归属、缺失数据的处理都钉死，防止以后又混成一行。
 */
class UsageMathTest {

    @Test
    fun `cache hit rate uses cached over cached plus uncached`() {
        // 1000 输入里 800 命中、200 未命中 → 80%
        val usage = CacheUsage.of(promptTokens = 1000, cachedTokens = 800, cacheWriteTokens = 0)
        assertEquals(800L, usage.cachedTokens)
        assertEquals(200L, usage.uncachedInputTokens)
        assertEquals(0.8, usage.hitRate!!, 1e-9)
        assertEquals("80.00%", usage.hitRatePercent(digits = 2))
    }

    @Test
    fun `cache write is neither a hit nor a miss`() {
        // Anthropic 口径：输入 1000 = 缓存读取 600 + 缓存写入 300 + 未命中 100
        val usage = CacheUsage.of(promptTokens = 1000, cachedTokens = 600, cacheWriteTokens = 300)
        assertEquals(600L, usage.cachedTokens)
        assertEquals(300L, usage.cacheWriteTokens)
        assertEquals(100L, usage.uncachedInputTokens)
        // 命中率只看 600 / (600 + 100)，缓存写入不进分母
        assertEquals(600.0 / 700.0, usage.hitRate!!, 1e-9)
    }

    @Test
    fun `cache hit rate is null when nothing was reported`() {
        val usage = CacheUsage.of(promptTokens = 0, cachedTokens = 0, cacheWriteTokens = 0)
        assertNull("没有可测输入时是未上报，不是 0%", usage.hitRate)
        assertNull(usage.hitRatePercent())
    }

    @Test
    fun `cached tokens are clamped to prompt tokens`() {
        // 个别服务端把缓存读取单独计，可能出现 cached > prompt；不能算出超过 100% 的命中率
        val usage = CacheUsage.of(promptTokens = 500, cachedTokens = 900, cacheWriteTokens = 0)
        assertEquals(500L, usage.cachedTokens)
        assertEquals(0L, usage.uncachedInputTokens)
        assertEquals(1.0, usage.hitRate!!, 1e-9)
    }

    @Test
    fun `negative or missing fields do not produce negative input`() {
        val usage = CacheUsage.of(promptTokens = 100, cachedTokens = -10, cacheWriteTokens = -5)
        assertEquals(0L, usage.cachedTokens)
        assertEquals(100L, usage.uncachedInputTokens)
        assertTrue(usage.measuredInputTokens >= 0)
    }

    @Test
    fun `context occupancy is separate from cache hit rate`() {
        val occupancy = ContextOccupancy(usedTokens = 144_100, windowTokens = 1_000_000)
        assertEquals(0.1441f, occupancy.fraction!!, 1e-4f)
        assertEquals(14, occupancy.percent!!)

        // 同一轮请求可以「上下文占用很低、命中率很高」，两个数字互不换算
        val cache = CacheUsage.of(promptTokens = 144_000, cachedTokens = 143_400, cacheWriteTokens = 0)
        assertTrue(occupancy.fraction!! < 0.2f)
        assertTrue(cache.hitRate!! > 0.99)
    }

    @Test
    fun `unknown window keeps used tokens but no fraction`() {
        val occupancy = ContextOccupancy(usedTokens = 12_300, windowTokens = null)
        assertNull(occupancy.fraction)
        assertNull(occupancy.percent)
    }

    @Test
    fun `zero window is treated as unknown instead of divide by zero`() {
        val occupancy = ContextOccupancy(usedTokens = 12_300, windowTokens = 0)
        assertNull(occupancy.fraction)
    }

    @Test
    fun `token usage conversion keeps provider semantics`() {
        val usage = TokenUsage(
            promptTokens = 2000,
            completionTokens = 300,
            cachedTokens = 1500,
            cacheWriteTokens = 200,
            reasoningTokens = 100,
        )
        val cache = CacheUsage.of(usage)
        assertEquals(1500L, cache.cachedTokens)
        assertEquals(200L, cache.cacheWriteTokens)
        assertEquals(300L, cache.uncachedInputTokens)
        assertEquals(1500.0 / 1800.0, cache.hitRate!!, 1e-9)
    }
}
