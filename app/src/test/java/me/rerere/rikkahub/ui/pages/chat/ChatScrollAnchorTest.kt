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

    @Test fun minHeightCountsTheAnchorPeekOffset() {
        // 锚点滚到顶部之上的部分也要算进补白高度，否则回复下面会留一屏空白。
        assertEquals(900, chatAnchorLastNodeMinHeight(800, 200, anchorOffset = 300))
        assertEquals(0, chatAnchorLastNodeMinHeight(800, 1200, anchorOffset = 300))
    }

    @Test fun peekOffsetIsNonZeroAndBoundedByMessageHeightForLongMessages() {
        // 900px 的长消息、露出高度 480px：首行必须滚出非零偏移，且偏移不会超过消息自身高度。
        val offset = chatAnchorPeekOffset(messageHeight = 900, peekPx = 480)
        assertTrue(offset > 0)
        assertTrue(offset <= 900)
        assertEquals(420, offset)
    }

    @Test fun shortMessageHasZeroPeekOffset() {
        // 消息不高于露出高度时不往上滚；恰好等高也不产生偏移。
        assertEquals(0, chatAnchorPeekOffset(messageHeight = 100, peekPx = 480))
        assertEquals(0, chatAnchorPeekOffset(messageHeight = 480, peekPx = 480))
    }

    @Test fun measuredAnchorHeightAndOffsetSurviveWindowCoordinateSwitch() {
        val anchor = ChatScrollAnchorState()
        val user = node(MessageRole.USER)
        anchor.anchorNextUserMessage(emptyList())
        anchor.onMessagesChanged(listOf(user))
        anchor.anchorMessageHeight = 900

        // 会话坐标整体换掉（窗口态 ↔ 全量态）后，量到的高度与据此算出的偏移不能被重置或漂移。
        anchor.updateWindow(ChatWindowCoordinates(historyStart = 9_880, start = 0, topOffset = 1, endExclusive = 120))
        anchor.updateWindow(ChatWindowCoordinates(historyStart = 0, start = 8_760, topOffset = 0, endExclusive = 8_880))

        assertEquals(900, anchor.anchorMessageHeight)
        assertEquals(420, chatAnchorPeekOffset(anchor.anchorMessageHeight, peekPx = 480))
        // 坐标快照本身按新窗口解析，不残留旧 start 拷贝。
        assertEquals(-1, anchor.arrayToLazy(0))
        assertEquals(0, anchor.arrayToLazy(8_760))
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
