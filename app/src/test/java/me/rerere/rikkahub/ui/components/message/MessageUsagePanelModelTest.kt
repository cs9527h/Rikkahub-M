package me.rerere.rikkahub.ui.components.message

import me.rerere.ai.core.TokenUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-014：用量面板的数据组装。
 *
 * 面板的三块内容各自有独立的缺失语义：
 * - 上下文：只有最近一次回报的输入+输出，窗口未知就只显示已用；
 * - 缓存：只有输入 Token > 0 时才有意义，否则显示未上报；
 * - 累计：只有多步调用才展示，单次请求重复显示一遍总量就是噪声。
 */
class MessageUsagePanelModelTest {

    private fun usage(
        prompt: Int = 1200,
        completion: Int = 300,
        cached: Int = 900,
        cacheWrite: Int = 0,
        reasoning: Int = 0,
    ) = TokenUsage(
        promptTokens = prompt,
        completionTokens = completion,
        cachedTokens = cached,
        cacheWriteTokens = cacheWrite,
        reasoningTokens = reasoning,
    )

    @Test
    fun `no usage at all produces no panel`() {
        assertNull(buildMessageUsagePanelData(null, null, 1, 1000, 200_000))
    }

    @Test
    fun `context uses prompt plus completion over the window`() {
        val data = buildMessageUsagePanelData(
            lastUsage = usage(prompt = 1200, completion = 300),
            total = usage(),
            steps = 1,
            durationMillis = 5000,
            contextWindow = 200_000,
        )!!
        assertEquals(1500, data.context!!.usedTokens)
        assertEquals(200_000, data.context.windowTokens)
        assertEquals(0.0075f, data.context.fraction!!, 1e-6f)
    }

    @Test
    fun `missing window keeps used tokens and no fraction`() {
        val data = buildMessageUsagePanelData(usage(), usage(), 1, null, null)!!
        assertEquals(1500, data.context!!.usedTokens)
        assertNull(data.context.windowTokens)
        assertNull(data.context.fraction)
    }

    @Test
    fun `zero window is treated as unknown`() {
        val data = buildMessageUsagePanelData(usage(), usage(), 1, null, 0)!!
        assertNull(data.context!!.fraction)
    }

    @Test
    fun `cache block is omitted when no input was reported`() {
        val data = buildMessageUsagePanelData(
            lastUsage = usage(prompt = 0, completion = 40, cached = 0),
            total = null,
            steps = 1,
            durationMillis = null,
            contextWindow = null,
        )!!
        assertNull(data.cache)
        assertEquals(40, data.outputTokens)
    }

    @Test
    fun `providers that never report cache fields get no hit rate`() {
        // 只回报 prompt/completion 的 OpenAI 兼容端点：没有缓存字段 ≠ 命中率 0%
        val data = buildMessageUsagePanelData(
            lastUsage = usage(prompt = 900, completion = 40, cached = 0),
            total = null,
            steps = 1,
            durationMillis = null,
            contextWindow = null,
        )!!
        assertNull("没有缓存字段时必须走「未上报」，不能算出 0% 命中率", data.cache)
        assertEquals(40, data.outputTokens)
        // 上下文占用照常，和缓存口径互不影响
        assertEquals(940, data.context!!.usedTokens)
    }

    @Test
    fun `cache write is surfaced but not counted as a miss`() {
        val data = buildMessageUsagePanelData(
            lastUsage = usage(prompt = 1000, completion = 100, cached = 600, cacheWrite = 300),
            total = null,
            steps = 1,
            durationMillis = null,
            contextWindow = null,
        )!!
        assertEquals(600L, data.cache!!.cachedTokens)
        assertEquals(300L, data.cache!!.cacheWriteTokens)
        assertEquals(100L, data.cache!!.uncachedInputTokens)
        assertEquals(600.0 / 700.0, data.cache!!.hitRate!!, 1e-9)
    }

    @Test
    fun `speed comes from total output over elapsed time`() {
        val data = buildMessageUsagePanelData(
            lastUsage = usage(),
            total = usage(prompt = 2400, completion = 500),
            steps = 2,
            durationMillis = 2000,
            contextWindow = null,
        )!!
        assertEquals(250f, data.speedTps!!, 1e-3f)
    }

    @Test
    fun `speed is null without a positive duration`() {
        val data = buildMessageUsagePanelData(usage(), usage(), 1, 0, null)!!
        assertNull(data.speedTps)
        assertNull(data.durationMillis)
    }

    @Test
    fun `totals are only shown for multi step replies`() {
        val single = buildMessageUsagePanelData(usage(), usage(), 1, null, null)!!
        assertFalse(single.showsTotals)
        assertNull(single.totalInputTokens)

        val multi = buildMessageUsagePanelData(usage(), usage(prompt = 3600, completion = 900), 3, null, null)!!
        assertTrue(multi.showsTotals)
        assertEquals(3600, multi.totalInputTokens)
        assertEquals(900, multi.totalOutputTokens)
        assertEquals(3, multi.steps)
    }

    @Test
    fun `multi step output uses the same basis as speed`() {
        val data = buildMessageUsagePanelData(
            lastUsage = usage(completion = 300),
            total = usage(prompt = 2400, completion = 500),
            steps = 2,
            durationMillis = 2000,
            contextWindow = null,
        )!!
        // 速度按总输出/总时长算，旁边显示的输出数也必须是总输出，否则两个数互相对不上。
        assertEquals(500, data.outputTokens)
        assertEquals(data.totalOutputTokens, data.outputTokens)
        assertEquals(250f, data.speedTps!!, 1e-3f)
    }

    @Test
    fun `reasoning tokens are separate from output`() {
        val data = buildMessageUsagePanelData(
            lastUsage = usage(completion = 500, reasoning = 320),
            total = null,
            steps = 1,
            durationMillis = null,
            contextWindow = null,
        )!!
        assertEquals(500, data.outputTokens)
        assertEquals(320, data.reasoningTokens)
    }
}
