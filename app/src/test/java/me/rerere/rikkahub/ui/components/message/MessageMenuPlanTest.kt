package me.rerere.rikkahub.ui.components.message

import me.rerere.ai.core.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test
    fun `plan keeps every action exactly once`() {
        val actions = messageMenuActions(availability())
        val plan = planMessageMenu(actions)
        assertEquals(actions, plan.allActions)
        assertEquals(actions.size, plan.allActions.toSet().size)
    }

    @Test
    fun `delete is the only destructive action and sits at the bottom`() {
        val plan = planMessageMenu(messageMenuActions(availability()))
        assertEquals(MessageActionId.Delete, plan.destructive)
        assertEquals(MessageActionId.Delete, plan.allActions.last())
        assertEquals(1, plan.allActions.count { it.isDestructive })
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
            ),
            plan.quickActions,
        )
    }

    @Test
    fun `more list keeps canonical order`() {
        val plan = planMessageMenu(messageMenuActions(availability(retryStep = true)))
        assertEquals(
            listOf(
                MessageActionId.Regenerate,
                MessageActionId.Share,
                MessageActionId.Fork,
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
        assertEquals(MessageActionId.Delete, plan.destructive)
    }

    @Test
    fun `no text message still offers edit and delete`() {
        val plan = planMessageMenu(
            messageMenuActions(
                availability(hasText = false, quote = false)
            )
        )
        assertEquals(listOf(MessageActionId.Edit), plan.quickActions)
        assertTrue(MessageActionId.CopyText !in plan.allActions)
        assertTrue(MessageActionId.WebPreview !in plan.allActions)
        assertEquals(MessageActionId.Delete, plan.destructive)
    }

    @Test
    fun `destructive slot is empty when delete is filtered out`() {
        val plan = planMessageMenu(listOf(MessageActionId.Edit, MessageActionId.Share))
        assertNull(plan.destructive)
        assertEquals(listOf(MessageActionId.Edit), plan.quickActions)
        assertEquals(listOf(MessageActionId.Share), plan.moreActions)
    }

    @Test
    fun `regenerate confirmation only applies to user messages`() {
        assertTrue(MessageActionId.Regenerate.requiresConfirmation(MessageRole.USER))
        assertTrue(!MessageActionId.Regenerate.requiresConfirmation(MessageRole.ASSISTANT))
        assertTrue(MessageActionId.Delete.requiresConfirmation(MessageRole.ASSISTANT))
    }
}
