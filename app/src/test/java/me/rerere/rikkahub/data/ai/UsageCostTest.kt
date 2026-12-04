package me.rerere.rikkahub.data.ai

import me.rerere.ai.provider.Currency
import me.rerere.ai.provider.ModelPricing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-026：费用计算只依赖四个 Token 桶与用户填的单价。
 *
 * 归一化后的 usage 里 promptTokens 包含缓存命中与缓存写入，所以先扣掉这两个桶再按输入价算。
 */
class UsageCostTest {

    private val pricing = ModelPricing(
        inputPerMillion = 1.0,
        outputPerMillion = 2.0,
        cacheReadPerMillion = 0.1,
        cacheWritePerMillion = 1.25,
        currency = Currency.USD,
    )

    @Test
    fun `cache buckets are priced separately from uncached input`() {
        val cost = UsageCost.of(
            promptTokens = 1_000,
            completionTokens = 400,
            cachedTokens = 200,
            cacheWriteTokens = 100,
            pricing = pricing,
        )
        // 700 * 1 + 200 * 0.1 + 100 * 1.25 + 400 * 2 = 1645 / 1e6
        assertEquals(0.001645, cost, 1e-12)
    }

    @Test
    fun `overlapping cache buckets never produce a negative charge`() {
        val cost = UsageCost.of(
            promptTokens = 100,
            completionTokens = 0,
            cachedTokens = 80,
            cacheWriteTokens = 80,
            pricing = pricing,
        )
        // 只扣到 0 为止：80 缓存读 + 20 缓存写 = 100
        assertEquals((80 * 0.1 + 20 * 1.25) / 1_000_000.0, cost, 1e-12)
        assertTrue(cost >= 0.0)
    }

    @Test
    fun `cached tokens larger than prompt are clamped`() {
        val cost = UsageCost.of(
            promptTokens = 10,
            completionTokens = 0,
            cachedTokens = 50,
            cacheWriteTokens = 0,
            pricing = pricing,
        )
        assertEquals(10 * 0.1 / 1_000_000.0, cost, 1e-12)
    }

    @Test
    fun `cache buckets fall back to the input price when their own price is unset`() {
        // 只填了输入/输出价的常见配置：缓存 Token 不能被算成免费
        val inputOnly = ModelPricing(inputPerMillion = 1.0, outputPerMillion = 2.0)
        val cost = UsageCost.of(
            promptTokens = 1_000,
            completionTokens = 0,
            cachedTokens = 900,
            cacheWriteTokens = 100,
            pricing = inputOnly,
        )
        assertEquals(1_000 * 1.0 / 1_000_000.0, cost, 1e-12)
    }

    @Test
    fun `configured cache prices still win over the input fallback`() {
        val cacheOnly = ModelPricing(inputPerMillion = 1.0, cacheReadPerMillion = 0.1)
        // 缓存写单价没填 → 退回输入价
        val cost = UsageCost.of(
            promptTokens = 1_000,
            completionTokens = 0,
            cachedTokens = 500,
            cacheWriteTokens = 500,
            pricing = cacheOnly,
        )
        assertEquals((500 * 0.1 + 500 * 1.0) / 1_000_000.0, cost, 1e-12)
    }

    @Test
    fun `unconfigured pricing costs nothing and is not treated as a real zero`() {
        val empty = ModelPricing()
        assertEquals(0.0, UsageCost.of(1_000, 1_000, 0, 0, empty), 0.0)
        assertTrue(!empty.isConfigured)
    }

    @Test
    fun `zero token usage costs zero`() {
        assertEquals(0.0, UsageCost.of(0, 0, 0, 0, pricing), 0.0)
    }

    @Test
    fun `reasoning tokens are split out of output instead of double charged`() {
        val withReasoningPrice = pricing.copy(reasoningPerMillion = 5.0)
        val cost = UsageCost.of(
            promptTokens = 0,
            completionTokens = 1_000,
            cachedTokens = 0,
            cacheWriteTokens = 0,
            reasoningTokens = 400,
            pricing = withReasoningPrice,
        )
        // 600 可见输出 * 2 + 400 推理 * 5 = 3200 / 1e6，而不是 1000 * 2 + 400 * 5
        assertEquals(0.0032, cost, 1e-12)
    }

    @Test
    fun `missing reasoning price falls back to output price`() {
        val cost = UsageCost.of(
            promptTokens = 0,
            completionTokens = 1_000,
            cachedTokens = 0,
            cacheWriteTokens = 0,
            reasoningTokens = 400,
            pricing = pricing,
        )
        // 与不拆分时一致：1000 * 2
        assertEquals(0.002, cost, 1e-12)
    }

    @Test
    fun `reasoning larger than completion is clamped`() {
        val cost = UsageCost.of(
            promptTokens = 0,
            completionTokens = 100,
            cachedTokens = 0,
            cacheWriteTokens = 0,
            reasoningTokens = 900,
            pricing = pricing.copy(reasoningPerMillion = 5.0),
        )
        assertEquals(100 * 5.0 / 1_000_000.0, cost, 1e-12)
    }
}
