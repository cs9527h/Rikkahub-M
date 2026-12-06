package me.rerere.rikkahub.ui.components.message

import me.rerere.ai.core.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-014：消息菜单分组。
 *
 * 菜单从「十几张大卡片纵排」改成「宫格 + 紧凑列表 + 独立删除」后，最怕的是分组时
 * 漏项、重复或把删除挪到中间。这里对每种可用性组合断言三件事：
 * 1. 动作一个不少、一个不多；
 * 2. 删除永远是唯一的危险项，且排在最底部；
 * 3. 高频组只放复制/选择复制/引用/编辑。
 */
class MessageMenuPlanTest {

    private fun availability(
        assistant: Boolean = true,
        hasText: Boolean = true,
        tts: Boolean = true,
        translate: Boolean = true,
        quote: Boolean = true,
        favorite: Boolean = true,
        retryStep: Boolean = false,
        regenerate: Boolean = true,
    ) = MessageMenuAvailability(
        isAssistantMessage = assistant,
        hasTextContent = hasText,
        ttsAvailable = tts,
        canTranslate = translate,
        canQuote = quote,
        canToggleFavorite = favorite,
        canRetryStep = retryStep,
        canRegenerate = regenerate,
    )

    /**
     * 全量可用性组合：菜单分组最怕「某一组不可用时漏项/重复」，只测默认那一种很容易漏。
     */
    private val allAvailabilities: List<MessageMenuAvailability> = buildList {
        for (assistant in listOf(true, false)) {
            for (hasText in listOf(true, false)) {
                for (tts in listOf(true, false)) {
                    for (regenerate in listOf(true, false)) {
                        add(
                            availability(
                                assistant = assistant,
                                hasText = hasText,
                                tts = tts,
                                translate = assistant,
                                regenerate = regenerate,
                            )
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `plan keeps every action exactly once`() {
        allAvailabilities.forEach { availability ->
            val actions = messageMenuActions(availability)
            val plan = planMessageMenu(actions)
            assertEquals("分组后动作顺序/数量必须和原菜单一致：$availability", actions, plan.allActions)
            assertEquals("同一动作不能出现两次：$availability", actions.size, plan.allActions.toSet().size)
        }
    }

    @Test
    fun `delete is the only destructive action and sits at the bottom`() {
        allAvailabilities.forEach { availability ->
            val plan = planMessageMenu(messageMenuActions(availability))
            assertEquals("危险段只放删除：$availability", listOf(MessageActionId.Delete), plan.destructive)
            assertEquals("删除必须是最后一项：$availability", MessageActionId.Delete, plan.allActions.last())
            assertEquals("危险动作只能有一个：$availability", 1, plan.allActions.count { it.isDestructive })
        }
    }

    @Test
    fun `plan keeps canonical order across the three sections`() {
        // 分组不能只留第一个危险动作：以后再加一个危险动作时菜单不允许静默少一项
        val plan = planMessageMenu(
            listOf(
                MessageActionId.Edit,
                MessageActionId.Delete,
                MessageActionId.Regenerate,
            )
        )
        // 重新生成已经上移到高频宫格，不再落在「更多」里
        assertEquals(listOf(MessageActionId.Edit, MessageActionId.Regenerate), plan.quickActions)
        assertEquals(emptyList<MessageActionId>(), plan.moreActions)
        assertEquals(listOf(MessageActionId.Delete), plan.destructive)
        assertEquals(listOf(MessageActionId.Edit, MessageActionId.Regenerate, MessageActionId.Delete), plan.allActions)
    }

    @Test
    fun `quick grid only contains common actions`() {
        val plan = planMessageMenu(messageMenuActions(availability()))
        assertTrue(plan.quickActions.all { it.group == MessageActionGroup.Common })
        assertEquals(
            listOf(
                MessageActionId.CopyText,
                MessageActionId.SelectAndCopy,
                MessageActionId.Quote,
                MessageActionId.Edit,
                MessageActionId.Regenerate,
                MessageActionId.Fork,
            ),
            plan.quickActions,
        )
    }

    @Test
    fun `more list keeps canonical order`() {
        val plan = planMessageMenu(messageMenuActions(availability(retryStep = true)))
        assertEquals(
            listOf(
                MessageActionId.Share,
                MessageActionId.Favorite,
                MessageActionId.Speak,
                MessageActionId.Translate,
                MessageActionId.RetryStep,
                MessageActionId.WebPreview,
            ),
            plan.moreActions,
        )
    }

    @Test
    fun `user messages do not get assistant-only actions`() {
        val plan = planMessageMenu(
            messageMenuActions(
                availability(
                    assistant = false,
                    tts = false,
                    translate = false,
                )
            )
        )
        assertTrue(MessageActionId.Speak !in plan.allActions)
        assertTrue(MessageActionId.Translate !in plan.allActions)
        // 用户消息的引用/编辑仍然可用，删除仍在最后
        assertTrue(MessageActionId.Quote in plan.quickActions)
        assertEquals(listOf(MessageActionId.Delete), plan.destructive)
    }

    @Test
    fun `no text message still offers edit and delete`() {
        val plan = planMessageMenu(
            messageMenuActions(
                availability(hasText = false, quote = false)
            )
        )
        assertEquals(listOf(MessageActionId.Edit, MessageActionId.Regenerate, MessageActionId.Fork), plan.quickActions)
        assertTrue(MessageActionId.CopyText !in plan.allActions)
        assertTrue(MessageActionId.WebPreview !in plan.allActions)
        assertEquals(listOf(MessageActionId.Delete), plan.destructive)
    }

    @Test
    fun `destructive slot is empty when delete is filtered out`() {
        val plan = planMessageMenu(listOf(MessageActionId.Edit, MessageActionId.Share))
        assertEquals(emptyList<MessageActionId>(), plan.destructive)
        assertEquals(listOf(MessageActionId.Edit), plan.quickActions)
        assertEquals(listOf(MessageActionId.Share), plan.moreActions)
    }

    @Test
    fun `regenerate confirmation only applies to user messages`() {
        assertTrue(MessageActionId.Regenerate.requiresConfirmation(MessageRole.USER))
        assertTrue(!MessageActionId.Regenerate.requiresConfirmation(MessageRole.ASSISTANT))
        assertTrue(MessageActionId.Delete.requiresConfirmation(MessageRole.ASSISTANT))
    }

    @Test
    fun `quick grid balances rows instead of leaving gaps`() {
        val full = listOf(
            MessageActionId.CopyText, MessageActionId.SelectAndCopy, MessageActionId.Quote,
            MessageActionId.Edit, MessageActionId.Regenerate, MessageActionId.Fork,
        )
        assertEquals(listOf(full.take(3), full.drop(3)), balancedRows(full, 3))
        assertEquals(
            listOf(full.take(2), full.subList(2, 4), full.takeLast(2)),
            balancedRows(full, 2),
        )
        assertEquals(listOf(full.take(2), full.subList(2, 4)), balancedRows(full.take(4), 3))
        assertEquals(listOf(full.take(3), full.subList(3, 5)), balancedRows(full.take(5), 3))
        assertEquals(listOf(full.take(1)), balancedRows(full.take(1), 3))
        assertEquals(emptyList<List<MessageActionId>>(), balancedRows(emptyList(), 3))
    }
}
