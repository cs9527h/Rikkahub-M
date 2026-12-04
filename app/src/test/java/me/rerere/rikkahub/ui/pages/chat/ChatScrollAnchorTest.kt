package me.rerere.rikkahub.ui.pages.chat

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.MessageNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatScrollAnchorTest {
    private fun node(
        role: MessageRole
    ) = MessageNode.of(UIMessage(role = role, parts = listOf(UIMessagePart.Text("text"))))

    @Test fun acceptedSendAnchorsOnlyTheNextRealUserMessage() {
        val old = node(MessageRole.USER)
        val notice = MessageNode.of(
            UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Notice("event", "done")))
        )
        val checkpoint = MessageNode.of(
            UIMessage(
                role = MessageRole.USER,
                parts = listOf(UIMessagePart.Text("summary")),
                isContextCheckpoint = true
            )
        )
        val state = ChatScrollAnchorState()
        state.anchorNextUserMessage(listOf(old))
        state.onMessagesChanged(listOf(old, notice, checkpoint, node(MessageRole.ASSISTANT)))
        assertTrue(state.awaitingUserMessage)
        assertNull(state.nodeId)
        val next = node(MessageRole.USER)
        state.onMessagesChanged(listOf(old, notice, checkpoint, next))
        assertEquals(next.id, state.nodeId)
        assertFalse(state.autoFollow)
    }

    @Test fun draggingWhileSendIsQueuedCancelsItsFutureJump() {
        val old = node(MessageRole.USER)
        val state = ChatScrollAnchorState()
        state.anchorNextUserMessage(listOf(old))
        state.onUserScroll()
        state.onMessagesChanged(listOf(old, node(MessageRole.USER)))
        assertNull(state.nodeId)
        assertFalse(state.awaitingUserMessage)
    }

    @Test fun regenerationAnchorsTheUserTurnInsteadOfTheAssistant() {
        val user = node(MessageRole.USER)
        val assistant = node(MessageRole.ASSISTANT)
        val state = ChatScrollAnchorState()
        state.anchorTurnOf(listOf(user, assistant), assistant.currentMessage.id)
        assertEquals(user.id, state.nodeId)
    }

    @Test fun interruptedAnimationLosesTheRightToRepin() {
        val user = node(MessageRole.USER)
        val state = ChatScrollAnchorState()
        state.anchorNextUserMessage(emptyList())
        state.onMessagesChanged(listOf(user))
        val request = state.scrollRequest
        assertTrue(state.beginScroll(request))
        state.onUserScroll()
        state.finishScroll(request, completed = true)
        assertFalse(state.pinned)
        assertEquals(user.id, state.nodeId)
    }

    @Test fun explicitBottomClearsPaddingTargetAndRestoresFollow() {
        val user = node(MessageRole.USER)
        val state = ChatScrollAnchorState()
        state.anchorNextUserMessage(emptyList())
        state.onMessagesChanged(listOf(user))
        assertTrue(state.beginScroll(state.scrollRequest))
        state.finishScroll(state.scrollRequest, completed = true)
        assertTrue(state.pinned)
        state.release()
        assertNull(state.nodeId)
        assertFalse(state.pinned)
        assertTrue(state.autoFollow)
    }

    @Test fun deletingTheAnchorReleasesItButChangingAssistantContentDoesNot() {
        val user = node(MessageRole.USER)
        val assistant = node(MessageRole.ASSISTANT)
        val state = ChatScrollAnchorState()
        state.anchorTurnOf(listOf(user, assistant), assistant.currentMessage.id)
        state.onMessagesChanged(
            listOf(
                user,
                assistant.copy(
                    messages = listOf(assistant.currentMessage.copy(parts = listOf(UIMessagePart.Text("more"))))
                )
            )
        )
        assertEquals(user.id, state.nodeId)
        state.onMessagesChanged(listOf(assistant))
        assertNull(state.nodeId)
        assertTrue(state.autoFollow)
    }

    @Test fun viewportPaddingIsBoundedAndLongRepliesNeedNoExtraSpace() {
        assertEquals(600, chatAnchorLastNodeMinHeight(800, 200))
        assertEquals(0, chatAnchorLastNodeMinHeight(800, 1200))
        assertEquals(0, chatAnchorLastNodeMinHeight(-1, 0))
    }

    @Test fun aTallAnchorLeavesOnlyItsPeekAboveTheFold() {
        // 比 peek 矮：完全置顶，偏移 0，行为和以前一致。
        assertEquals(0, chatAnchorOffset(anchorMessageHeight = 200, peekPx = 300))
        assertEquals(0, chatAnchorOffset(0, 300))
        // 比一屏还长：把多出来的部分滚上去，只留下 peek 的高度给回复让位。
        assertEquals(480, chatAnchorOffset(anchorMessageHeight = 780, peekPx = 300))
        assertEquals(0, chatAnchorOffset(300, 300))
    }

    @Test fun switchingAnchorClearsMeasuredHeightButRepinningTheSameTurnKeepsIt() {
        val user = node(MessageRole.USER)
        val assistant = node(MessageRole.ASSISTANT)
        val laterUser = node(MessageRole.USER)
        val laterAssistant = node(MessageRole.ASSISTANT)
        val state = ChatScrollAnchorState()
        state.anchorTurnOf(listOf(user, assistant), assistant.currentMessage.id)
        state.anchorMessageHeight = 900
        // 同一轮再次置顶（点引用/重试）不该清零，否则会先按 0 偏移闪一下。
        state.anchorTurnOf(listOf(user, assistant), assistant.currentMessage.id)
        assertEquals(900, state.anchorMessageHeight)
        // 换成另一条消息必须清零，不能拿旧消息的高度算偏移。
        state.anchorTurnOf(listOf(user, assistant, laterUser, laterAssistant), laterAssistant.currentMessage.id)
        assertEquals(laterUser.id, state.nodeId)
        assertEquals(0, state.anchorMessageHeight)
    }

    @Test fun anchorIndexRejectsBothSidesOfTheMeasuredWindow() {
        val anchor = ChatScrollAnchorState()
        // 窗口态：加载数组全局起点 9880，窗口在数组里占 [0,120)，顶部表头占一行。
        // 锚点只按数组下标换算；全局 ↔ 数组 的换算统一在 ChatWindowCoordinates 里。
        anchor.updateWindow(
            ChatWindowCoordinates(historyStart = 9_880, start = 0, topOffset = 1, endExclusive = 120),
        )
        assertEquals(-1, anchor.arrayToLazy(-1))
        assertEquals(1, anchor.arrayToLazy(0))
        assertEquals(120, anchor.arrayToLazy(119))
        assertEquals(-1, anchor.arrayToLazy(120))
    }

    @Test fun windowCoordinatesConvertBetweenGlobalArrayAndLazyIndexes() {
        val coords = ChatWindowCoordinates(historyStart = 9_880, start = 60, topOffset = 1, endExclusive = 180)
        // 全局 9900 → 数组 20，落在窗口 [60,180) 之外，行号解析为 -1。
        assertEquals(20, coords.globalToArray(9_900))
        assertEquals(-1, coords.globalToLazy(9_900))
        assertEquals(9_940, coords.arrayToGlobal(60))
        assertTrue(coords.containsGlobal(9_940))
        assertFalse(coords.containsGlobal(9_879))
        assertEquals(1, coords.arrayToLazy(60))
        assertEquals(120, coords.arrayToLazy(179))
        assertEquals(-1, coords.arrayToLazy(59))
        assertEquals(-1, coords.arrayToLazy(180))
        assertEquals(1, coords.globalToLazy(9_940))
    }

    @Test fun manualScrollRevokesTheAbilityToRevealAnOldAnchor() {
        val user = node(MessageRole.USER)
        val anchor = ChatScrollAnchorState()
        anchor.anchorNextUserMessage(emptyList())
        anchor.onMessagesChanged(listOf(user))
        assertTrue(anchor.hasActiveAnchorRequest)
        anchor.onUserScroll()
        assertEquals(user.id, anchor.nodeId)
        assertFalse(anchor.hasActiveAnchorRequest)
    }
}
