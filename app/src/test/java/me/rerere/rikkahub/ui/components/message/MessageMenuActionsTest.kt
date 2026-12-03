package me.rerere.rikkahub.ui.components.message

import me.rerere.ai.core.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageMenuActionsTest {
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

    @Test
    fun `common actions come first and delete is always last`() {
        val actions = messageMenuActions(fullAssistant)
        assertEquals(
            listOf(
                MessageActionId.CopyText,
                MessageActionId.SelectAndCopy,
                MessageActionId.Quote,
                MessageActionId.Edit,
                // canRegenerate = true 时重新生成也在菜单里，位置由 CANONICAL_ORDER 决定（Edit 之后）
                MessageActionId.Regenerate,
                MessageActionId.Share,
                MessageActionId.Fork,
                MessageActionId.Favorite,
                MessageActionId.Speak,
                MessageActionId.Translate,
                MessageActionId.RetryStep,
                MessageActionId.WebPreview,
                MessageActionId.Delete,
            ),
            actions,
        )
        assertEquals(MessageActionId.Delete, actions.last())
    }

    @Test
    fun `groups stay contiguous so segmented shapes never break`() {
        val groups = messageMenuActions(fullAssistant).map { it.group }
        val collapsed = groups.filterIndexed { index, group -> index == 0 || groups[index - 1] != group }
        // 每组只允许出现一次，说明同组动作没有被别的组插开
        assertEquals(collapsed.distinct().size, collapsed.size)
        assertEquals(MessageActionGroup.Common, groups.first())
        assertEquals(MessageActionGroup.Dangerous, groups.last())
    }

    @Test
    fun `assistant only actions disappear for user messages and disabled capabilities`() {
        val userMenu = messageMenuActions(
            fullAssistant.copy(isAssistantMessage = false, ttsAvailable = false, canTranslate = false)
        )
        assertFalse(MessageActionId.Speak in userMenu)
        assertFalse(MessageActionId.Translate in userMenu)
        assertTrue(MessageActionId.Regenerate in userMenu)
        assertTrue(MessageActionId.Delete in userMenu)

        val noCapabilities = messageMenuActions(
            MessageMenuAvailability(
                isAssistantMessage = true,
                hasTextContent = false,
                ttsAvailable = false,
                canTranslate = false,
                canQuote = false,
                canToggleFavorite = false,
                canRetryStep = false,
                canRegenerate = false,
            )
        )
        assertEquals(
            listOf(
                MessageActionId.SelectAndCopy,
                MessageActionId.Edit,
                MessageActionId.Share,
                MessageActionId.Fork,
                MessageActionId.Delete,
            ),
            noCapabilities,
        )
    }

    @Test
    fun `speak only appears when tts is ready and retry only for failure resume`() {
        assertFalse(
            MessageActionId.Speak in messageMenuActions(fullAssistant.copy(ttsAvailable = false))
        )
        assertFalse(
            MessageActionId.RetryStep in messageMenuActions(fullAssistant.copy(canRetryStep = false))
        )
        assertTrue(
            MessageActionId.RetryStep in messageMenuActions(fullAssistant)
        )
    }

    @Test
    fun `delete always confirms while regenerate only confirms over user messages`() {
        assertTrue(MessageActionId.Delete.requiresConfirmation(MessageRole.ASSISTANT))
        assertTrue(MessageActionId.Delete.requiresConfirmation(MessageRole.USER))
        assertTrue(MessageActionId.Regenerate.requiresConfirmation(MessageRole.USER))
        assertFalse(MessageActionId.Regenerate.requiresConfirmation(MessageRole.ASSISTANT))
        assertFalse(MessageActionId.CopyText.requiresConfirmation(MessageRole.USER))
        assertFalse(MessageActionId.Quote.requiresConfirmation(MessageRole.ASSISTANT))
    }

    @Test
    fun `only delete is styled as destructive`() {
        assertTrue(MessageActionId.Delete.isDestructive)
        MessageActionId.entries.filter { it != MessageActionId.Delete }.forEach {
            assertFalse("$it must not be destructive", it.isDestructive)
        }
    }

    @Test
    fun `regenerate disappears when the caller has no regenerate entry`() {
        // 菜单项的图标和回调在渲染层补齐；可用性说「有」而渲染层没有，就会落到 checkNotNull 上崩掉
        val withoutRegenerate = messageMenuActions(fullAssistant.copy(canRegenerate = false))
        assertFalse(MessageActionId.Regenerate in withoutRegenerate)
        assertEquals(MessageActionId.Delete, withoutRegenerate.last())

        val withRegenerate = messageMenuActions(fullAssistant)
        assertTrue(MessageActionId.Regenerate in withRegenerate)
    }

    @Test
    fun `menu never repeats an action`() {
        val actions = messageMenuActions(fullAssistant)
        assertEquals(actions.size, actions.distinct().size)
    }
}
