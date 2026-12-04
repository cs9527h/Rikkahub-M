package me.rerere.rikkahub.data.ai

import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.provider.Currency
import me.rerere.ai.provider.ModelPricing
import me.rerere.ai.ui.TokenUsageSource
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.resolveUsageSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-026 / RM-025 费用与用量口径的桥接回归。
 *
 * 上游：Provider 回报的 [TokenUsage] 五桶（四协议解析见 `ProviderTokenUsageSplitTest`）；
 * 中游：[UsageRecorder] 落库（映射见 `UsageRecorderTest`）；本类补齐最后一段——
 * 流水桶进入 [UsageCost] 的计费口径，以及「未回报 usage 不伪造数字」的边界。
 *
 * 费用计算器只接受 Provider 五桶；本地估算路径不传入任何 token 桶，因此估算值不可能
 * 冒充真实用量进入账单。不调用真实供应商，真实账单金额仍需 API Key 核对（外部阻塞）。
 */
class UsageCostProvenanceBridgeTest {

    private val pricing = ModelPricing(
        inputPerMillion = 1.0,
        outputPerMillion = 2.0,
        cacheReadPerMillion = 0.1,
        cacheWritePerMillion = 1.25,
        reasoningPerMillion = 5.0,
        currency = Currency.USD,
    )

    @Test
    fun `provider reported buckets flow unchanged into the cost calculator`() {
        // 模拟一次 Provider 回报：普通输入 10 + 缓存读 30 + 缓存写 20，输出 50，推理 8（子集）
        val usage = TokenUsage(
            promptTokens = 60,
            completionTokens = 50,
            cachedTokens = 30,
            cacheWriteTokens = 20,
            reasoningTokens = 8,
        )
        // 与 StatsVM 的调用点一致：逐桶传入，不做二次估算
        val cost = UsageCost.of(
            promptTokens = usage.promptTokens.toLong(),
            completionTokens = usage.completionTokens.toLong(),
            cachedTokens = usage.cachedTokens.toLong(),
            cacheWriteTokens = usage.cacheWriteTokens.toLong(),
            reasoningTokens = usage.reasoningTokens.toLong(),
            pricing = pricing,
        )
        // 未命中输入 = 60 - 30 - 20 = 10；可见输出 = 50 - 8 = 42；推理 8
        // 10*1 + 30*0.1 + 20*1.25 + 42*2 + 8*5 = 10 + 3 + 25 + 84 + 40 = 162 / 1e6
        assertEquals(0.000162, cost, 1e-12)
    }

    @Test
    fun `cache buckets are priced at their own rate and not charged again as uncached input`() {
        // 同样 1000 输入：全部未命中 vs 含 600 缓存读 + 200 缓存写
        val uncached = UsageCost.of(1_000, 0, 0, 0, pricing)
        val withCache = UsageCost.of(1_000, 0, 600, 200, pricing)
        assertTrue("命中缓存的输入费用必须低于全价输入", withCache < uncached)
        // 未命中部分 = 200：200*1 + 600*0.1 + 200*1.25 = 200 + 60 + 250 = 510 / 1e6
        assertEquals(0.000510, withCache, 1e-12)
    }

    @Test
    fun `reasoning tokens are split out of output and charged once`() {
        // 1000 输出，其中 400 推理：600 可见输出 * 2 + 400 推理 * 5 = 1200 + 2000 = 3200 / 1e6
        val cost = UsageCost.of(0, 1_000, 0, 0, reasoningTokens = 400, pricing = pricing)
        assertEquals(0.0032, cost, 1e-12)
    }

    @Test
    fun `unconfigured pricing yields zero cost and is not a real zero bill`() {
        val empty = ModelPricing()
        assertFalse(empty.isConfigured)
        assertEquals(0.0, UsageCost.of(1_000, 1_000, 0, 0, empty), 0.0)
    }

    @Test
    fun `absent provider usage produces no fabricated token bill`() {
        // 没有 Provider 回报：来源只能是 Estimated / Unavailable，估算值不进费用计算
        val textOnly = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("一段回复")),
        )
        val sourceText = textOnly.resolveUsageSource()
        assertTrue(
            "无回报时不应判定为 Provider 来源",
            sourceText.source == TokenUsageSource.Estimated ||
                sourceText.source == TokenUsageSource.Unavailable,
        )

        val mediaOnly = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Image("https://example.com/x.png")),
        )
        assertEquals(TokenUsageSource.Unavailable, mediaOnly.resolveUsageSource().source)

        // 费用计算器只接受 Provider 五桶；估算路径不传入任何 token 桶，因此不可能凭空产生费用
        assertEquals(0.0, UsageCost.of(0, 0, 0, 0, pricing), 0.0)
    }

    @Test
    fun `provider sourced usage is never overwritten by an estimate`() {
        val reported = TokenUsage(promptTokens = 1_200, completionTokens = 80, totalTokens = 1_280)
        val message = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("a rather long reply ".repeat(50))),
        ).copy(usage = reported, lastUsage = reported)

        assertEquals(TokenUsageSource.Provider, message.resolveUsageSource().source)
        assertNull(message.resolveUsageSource().estimatedTokens)
    }
}
