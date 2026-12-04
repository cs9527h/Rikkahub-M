package me.rerere.rikkahub.ui.components.message

import me.rerere.ai.core.TokenUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「界面太繁琐」的可断言部分（RM-011）。
 *
 * 这里守的是排版模型，不是像素：
 * 1. 消息操作菜单的三段排版——主操作行最多 4 项，其余进「更多」，删除单独一行，
 *    三段拼回去必须还是原来那份菜单（不少项、不重复、不换序）；
 * 2. 用量弹窗的默认视图——只留一行速度/耗时，累计与分项折进「详情」，
 *    常驻说明文字只在展开明细时出现。
 *
 * 真正的窄屏/大字号不重叠由 `ChatMessageMenuTest` 在模拟器上用真实 Compose 布局断言。
 */
class MessageCompactLayoutTest {
    private val fullAssistant = MessageMenuAvailability(
        isAssistantMessage = true,
        hasTextContent = true,
        ttsAvailable = true,
        canTranslate = true,
        canQuote = true,
        canToggleFavorite = true,
        canRetryStep = true,
        canRegenerate = true,
    )

    private fun usagePopup(stepCount: Int = 1, total: TokenUsage?, lastReported: Boolean, speed: Boolean = true, duration: Boolean = true) =
        usagePopupLayout(
            UsagePopupInput(
                stepCount = stepCount,
                total = total,
                hasLastReportedContext = lastReported,
                hasSpeed = speed,
                hasDuration = duration,
            )
        )

    // ---- 消息操作菜单 ----

    @Test
    fun `primary row keeps at most four routine actions`() {
        allAvailabilityCombinations.forEach { availability ->
            val layout = messageMenuLayout(availability)
            assertTrue(
                "主操作行不能超过 $PRIMARY_ACTION_LIMIT 项，否则窄屏又回到「满屏菜单」：$layout",
                layout.primary.size <= PRIMARY_ACTION_LIMIT,
            )
        }
    }

    @Test
    fun `sections rebuild exactly the flat menu without losing or duplicating anything`() {
        val availability = fullAssistant
        val flat = messageMenuActions(availability)
        val layout = messageMenuLayout(availability)

        // 三段拼回去必须和原始菜单是同一批动作：主操作行会重排（常用项提前），
        // 所以比的是集合与「段内相对顺序」，不是逐项位置。
        assertEquals("三段拼回去少了或多了动作", flat.toSet(), layout.all.toSet())
        assertEquals("同一项动作不能在菜单里出现两次", layout.all.size.toLong(), layout.all.distinct().size.toLong())
        assertEquals("删除必须单独一段且在最后", listOf(MessageActionId.Delete), layout.danger)
        assertEquals("删除必须是整份菜单的最后一项", flat.last(), layout.all.last())
        assertFalse("删除不能出现在主操作行", MessageActionId.Delete in layout.primary)
        assertFalse("删除不能混进「更多」", MessageActionId.Delete in layout.overflow)

        // 折叠段沿用 CANONICAL_ORDER：展开后仍然是从高频到低频
        val flatOverflowOrder = flat.filter { it in layout.overflow }
        assertEquals("折叠段的顺序不能被打乱", flatOverflowOrder, layout.overflow)
    }

    @Test
    fun `frequent actions are visible without expanding the overflow section`() {
        val assistant = messageMenuLayout(fullAssistant)
        assertTrue("复制必须在主操作行", MessageActionId.CopyText in assistant.primary)
        assertTrue("重新生成必须在主操作行", MessageActionId.Regenerate in assistant.primary)

        val userMessage = messageMenuLayout(
            fullAssistant.copy(isAssistantMessage = false, ttsAvailable = false, canTranslate = false)
        )
        assertTrue(MessageActionId.CopyText in userMessage.primary)
        assertTrue(MessageActionId.Regenerate in userMessage.primary)
        assertTrue("编辑是用户消息的常用动作", MessageActionId.Edit in userMessage.primary)
        assertFalse("用户消息不该出现朗读", MessageActionId.Speak in userMessage.primary)
    }

    @Test
    fun `low frequency actions stay folded instead of filling the sheet`() {
        val layout = messageMenuLayout(fullAssistant)
        assertTrue("分享属于低频动作", MessageActionId.Share in layout.overflow)
        assertTrue("分支属于低频动作", MessageActionId.Fork in layout.overflow)
        assertTrue("网页预览属于低频动作", MessageActionId.WebPreview in layout.overflow)
        assertTrue("折叠段不能把菜单吞掉", layout.overflow.isNotEmpty())
    }

    @Test
    fun `a degraded message still gets a compact menu`() {
        val bareAvailability = MessageMenuAvailability(
            isAssistantMessage = true,
            hasTextContent = false,
            ttsAvailable = false,
            canTranslate = false,
            canQuote = false,
            canToggleFavorite = false,
            canRetryStep = false,
            canRegenerate = false,
        )
        val bare = messageMenuLayout(bareAvailability)
        assertTrue("什么都不可用时也必须还有能点的项", bare.primary.isNotEmpty())
        assertEquals(listOf(MessageActionId.Delete), bare.danger)
        // 同样的可用性再算一次原始菜单，确认降级场景也没有漏项或重复
        assertEquals(messageMenuActions(bareAvailability).toSet(), bare.all.toSet())
        assertEquals(bare.all.size.toLong(), bare.all.distinct().size.toLong())
    }

    @Test
    fun `narrow screen or large font stacks the primary row instead of truncating`() {
        // 320dp 窄屏：并排四个动作每个只剩几十 dp，标签会被省略号吃掉 -> 竖排
        assertTrue("320dp 必须竖排", shouldStackPrimaryActions(fontScale = 1f, availableWidthDp = 320f, actionCount = 4))
        // 411dp 常字号：并排排得下，保持一行紧凑按钮
        assertFalse("411dp + 常字号不该变成竖排列表", shouldStackPrimaryActions(fontScale = 1f, availableWidthDp = 411f, actionCount = 4))
        // 字号 200%：复用 AccessibilityPolicy 的横排阈值
        assertTrue("200% 字号必须竖排", shouldStackPrimaryActions(fontScale = 2f, availableWidthDp = 411f, actionCount = 4))
        assertTrue("150% 是标称的临界档位", shouldStackPrimaryActions(fontScale = 1.5f, availableWidthDp = 411f, actionCount = 4))
        assertFalse("149% 仍然横排", shouldStackPrimaryActions(fontScale = 1.49f, availableWidthDp = 411f, actionCount = 4))
        // 只有一项动作时没必要占满一行
        assertFalse(shouldStackPrimaryActions(fontScale = 2f, availableWidthDp = 320f, actionCount = 1))
        // 宽度未知时按「放不下」处理，宁可竖排也不要截断
        assertTrue(shouldStackPrimaryActions(Float.NaN, Float.NaN, 4))
    }

    // ---- 用量弹窗 ----

    @Test
    fun `default usage view keeps a single compact number line`() {
        val layout = usagePopup(
            stepCount = 1,
            total = TokenUsage(promptTokens = 1200, completionTokens = 800, totalTokens = 2000),
            lastReported = true,
        )
        assertEquals(listOf(UsageMetric.Speed, UsageMetric.Duration), layout.headline)
        assertEquals("单步、有上下文时不该再平铺累计数字", emptyList<UsageMetric>(), layout.details)
        assertFalse("默认视图不再常驻「只统计已回报」说明", layout.showsFootnote)
    }

    @Test
    fun `secondary metrics fold away but stay reachable`() {
        val total = TokenUsage(
            promptTokens = 9000,
            completionTokens = 4000,
            totalTokens = 13000,
            cachedTokens = 3000,
            cacheWriteTokens = 500,
        )
        val layout = usagePopup(stepCount = 3, total = total, lastReported = true)
        assertEquals(listOf(UsageMetric.Steps, UsageMetric.TotalInput, UsageMetric.TotalCached, UsageMetric.CacheWrite, UsageMetric.TotalOutput), layout.details)
        assertTrue("有折叠明细时才解释「只统计服务端回报」", layout.showsFootnote)
        assertEquals("同一指标不能既在主行又在详情里", emptyList<UsageMetric>(), layout.headline.intersect(layout.details.toSet()).toList())
    }

    @Test
    fun `cache metrics appear only when the provider reported them`() {
        val noCache = usagePopup(
            stepCount = 2,
            total = TokenUsage(promptTokens = 500, completionTokens = 200, totalTokens = 700),
            lastReported = false,
        )
        assertFalse(UsageMetric.TotalCached in noCache.details)
        assertFalse(UsageMetric.CacheWrite in noCache.details)
        assertTrue(UsageMetric.TotalInput in noCache.details)
        assertTrue(UsageMetric.TotalOutput in noCache.details)
        // 没有最近一次上下文时累计值必须可查，否则用量就彻底看不见了
        assertTrue(noCache.details.contains(UsageMetric.TotalInput))
    }

    @Test
    fun `missing speed and duration leave the headline empty instead of printing placeholders`() {
        val layout = usagePopup(
            stepCount = 1,
            total = null,
            lastReported = true,
            speed = false,
            duration = false,
        )
        assertEquals(emptyList<UsageMetric>(), layout.headline)
        assertEquals(emptyList<UsageMetric>(), layout.details)
        assertFalse(layout.showsFootnote)
    }
}

/** 全量可用性组合，避免只测「最常见的那一种」 */
private val allAvailabilityCombinations: List<MessageMenuAvailability> = buildList {
    for (assistant in listOf(true, false)) {
        for (text in listOf(true, false)) {
            for (tts in listOf(true, false)) {
                for (regenerate in listOf(true, false)) {
                    add(
                        MessageMenuAvailability(
                            isAssistantMessage = assistant,
                            hasTextContent = text,
                            ttsAvailable = tts,
                            canTranslate = assistant,
                            canQuote = true,
                            canToggleFavorite = true,
                            canRetryStep = true,
                            canRegenerate = regenerate,
                        )
                    )
                }
            }
        }
    }
}
