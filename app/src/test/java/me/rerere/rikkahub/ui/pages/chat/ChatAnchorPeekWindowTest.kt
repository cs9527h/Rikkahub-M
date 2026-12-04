package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.ui.unit.IntSize
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.MessageNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-054：上游 `27f123daf` 的长消息置顶 Peek 偏移在 RM 的「窗口坐标 + 全局下标」内核里的回归。
 *
 * 覆盖两类问题：
 *  1. Peek 偏移参与末尾节点补白时只算一次（算两次会在回复下面留一段滚不到头的空白）；
 *  2. 置顶锚点的行号必须由 [ChatWindowCoordinates] 从全局下标换算，窗口切换 / 加载更早 /
 *     生成结束裁剪三种换数组的时机都不能把偏移落到另一条消息上。
 */
class ChatAnchorPeekWindowTest {
    private val peekPx = 480

    private data class FakeItem(
        override val index: Int,
        override val key: Any,
        override val offset: Int,
        override val size: Int,
    ) : LazyListItemInfo

    /** 只填 [lastNodeMinHeight] 真正会读的字段，其余沿用 Compose 接口的默认值。 */
    private class FakeLayout(
        override val visibleItemsInfo: List<LazyListItemInfo>,
        viewport: Int,
        beforePadding: Int = 0,
        afterPadding: Int = 0,
    ) : LazyListLayoutInfo {
        override val viewportStartOffset: Int = -beforePadding
        override val viewportEndOffset: Int = viewport - beforePadding
        override val totalItemsCount: Int = visibleItemsInfo.size
        override val viewportSize: IntSize = IntSize(1080, viewport)
        override val beforeContentPadding: Int = beforePadding
        override val afterContentPadding: Int = afterPadding
    }

    private fun userNode() = MessageNode.of(
        UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("turn")))
    )

    private fun messages(count: Int): List<MessageNode> = List(count) { userNode() }

    // ---------------------------------------------------------------- 补白高度

    @Test
    fun peekOffsetIsCountedOnceInTheLastNodePadding() {
        // 视口 2400、长用户消息 2040（露出 480 → 偏移 1560）、短回复 200、底部占位 5。
        val layout = FakeLayout(
            viewport = 2_400,
            visibleItemsInfo = listOf(
                FakeItem(index = 5, key = "user", offset = -1_560, size = 2_040),
                FakeItem(index = 6, key = "reply", offset = 480, size = 200),
                FakeItem(index = 7, key = "bottom", offset = 680, size = 5),
            ),
        )

        val minHeight = layout.lastNodeMinHeight(
            anchorIndex = 5,
            lastNodeIndex = 6,
            bottomKey = "bottom",
            anchorOffset = 1_560,
        )

        // 锚点顶到末尾节点顶之间已有 2045；末尾节点再补 1915，合计正好 视口 + 偏移。
        assertEquals(1_915, minHeight!!)
        val otherHeight = 680 + 5 - (-1_560) - 200
        assertEquals(
            "内容总长必须正好是视口 + Peek 偏移，多算一份偏移会在回复下面留空白",
            2_400 + 1_560,
            otherHeight + minHeight,
        )
    }

    @Test
    fun peekingPaddingLeavesNoScrollableBlankBelowTheReply() {
        // 同一组几何，换成生产里真正会出现的数字（长消息超过一屏）。
        val viewport = 2_400
        val messageHeight = 3_600
        val anchorOffset = chatAnchorPeekOffset(messageHeight, peekPx) // 3120
        assertEquals(3_120, anchorOffset)
        val replyHeight = 240
        val spacerHeight = 5
        val replyOffset = messageHeight - anchorOffset
        val layout = FakeLayout(
            viewport = viewport,
            visibleItemsInfo = listOf(
                FakeItem(index = 0, key = "load-older", offset = -anchorOffset - 60, size = 60),
                FakeItem(index = 1, key = "user", offset = -anchorOffset, size = messageHeight),
                FakeItem(index = 2, key = "reply", offset = replyOffset, size = replyHeight),
                FakeItem(index = 3, key = "bottom", offset = replyOffset + replyHeight, size = spacerHeight),
            ),
        )

        val minHeight = layout.lastNodeMinHeight(1, 2, "bottom", anchorOffset)!!
        val otherHeight = replyOffset + replyHeight + spacerHeight - (-anchorOffset) - replyHeight
        // 列表最大可滚距离 = 内容总长 - 视口；恰好等于锚点偏移时，置顶到位且下面没有多余空白。
        assertEquals(anchorOffset, otherHeight + minHeight - viewport)
    }

    @Test
    fun peekOffsetIsComputedFromTheMeasuredHeightInsteadOfBeingAConstant() {
        // Peek 是「消息高度 − 露出高度」算出来的，不是写死的常数：
        // 不同高度的消息给出不同偏移，而**露出高度恒等于 peek**。
        val heights = listOf(900, 2_040, 3_600, 7_688)
        val offsets = heights.map { chatAnchorPeekOffset(it, peekPx) }
        assertEquals(listOf(420, 1_560, 3_120, 7_208), offsets)
        assertEquals(
            "偏移必须随消息高度变化，否则就是把 peek 当成固定滚动量",
            heights.size,
            offsets.toSet().size,
        )
        for ((height, offset) in heights.zip(offsets)) {
            assertEquals("露出高度必须恒为 peek：height=$height", peekPx, height - offset)
        }
    }

    @Test
    fun shortPinnedMessageNeedsNoPeekHeightInThePadding() {
        val layout = FakeLayout(
            viewport = 2_400,
            visibleItemsInfo = listOf(
                FakeItem(index = 0, key = "user", offset = 0, size = 300),
                FakeItem(index = 1, key = "reply", offset = 300, size = 400),
                FakeItem(index = 2, key = "bottom", offset = 700, size = 5),
            ),
        )

        val minHeight = layout.lastNodeMinHeight(0, 1, "bottom", anchorOffset = 0)!!
        assertEquals(2_400, 305 + minHeight)
        assertEquals(0, chatAnchorPeekOffset(messageHeight = 300, peekPx = peekPx))
    }

    @Test
    fun anchorBelowTheVisibleRowsClaimsAFullViewportPlusThePeek() {
        val layout = FakeLayout(
            viewport = 2_400,
            visibleItemsInfo = listOf(FakeItem(index = 0, key = "first", offset = 0, size = 800)),
        )
        // 锚点还没组合：末尾节点要一次补满「视口 + 偏移」，否则列表滚不到 Peek 位置。
        assertEquals(3_960, layout.lastNodeMinHeight(9, 3, "bottom", anchorOffset = 1_560))
    }

    @Test
    fun offscreenAnchorOrEmptyLayoutKeepsThePreviousMinimum() {
        val layout = FakeLayout(
            viewport = 2_400,
            visibleItemsInfo = listOf(FakeItem(index = 0, key = "first", offset = 0, size = 800)),
        )
        assertNull(layout.lastNodeMinHeight(0, 3, "bottom", anchorOffset = 1_560))
        assertNull(FakeLayout(emptyList(), viewport = 2_400).lastNodeMinHeight(0, 0, "bottom", 0))
        // 内容内边距不能算进可见高度，否则补白又高出一段。
        val padded = FakeLayout(
            viewport = 2_400,
            beforePadding = 100,
            afterPadding = 50,
            visibleItemsInfo = listOf(
                FakeItem(index = 0, key = "user", offset = 0, size = 300),
                FakeItem(index = 1, key = "reply", offset = 300, size = 400),
                FakeItem(index = 2, key = "bottom", offset = 700, size = 5),
            ),
        )
        assertEquals(2_250, 305 + padded.lastNodeMinHeight(0, 1, "bottom", 0)!!)
    }

    // ------------------------------------------------- 窗口坐标：三种换数组时机

    @Test
    fun peekAnchorResolvesThroughGlobalIndexAtEveryWindowScale() {
        val page = ChatMessageWindowState.DEFAULT_PAGE_SIZE
        for (total in listOf(100, 1_000, 10_000)) {
            val loaded = page.coerceAtMost(total)
            val window = ChatMessageWindowState(initialCount = loaded)
            // 进入长会话：内存里只有最近一页。
            window.rebaseHistory(historyStart = total - loaded, totalCount = loaded)
            val beforeSend = messages(loaded)
            val anchor = ChatScrollAnchorState()
            anchor.anchorNextUserMessage(beforeSend)

            // 发送：补齐全量并追加新用户消息（数组全局下标 = total）。
            window.rebaseHistory(historyStart = 0, totalCount = total + 1)
            window.sync(total + 1, atBottom = true)
            val nodes = messages(total + 1)
            anchor.onMessagesChanged(nodes)
            anchor.updateWindow(window.coordinates(total + 1))
            anchor.anchorMessageHeight = 3_600

            val anchorArrayIndex = total
            val lazyIndex = anchor.arrayToLazy(anchorArrayIndex)
            val coordinates = window.coordinates(total + 1)
            assertEquals("total=$total 锚点必须落在窗口内：lazy=$lazyIndex", anchorArrayIndex, globalOfLazy(coordinates, lazyIndex))
            assertTrue("total=$total 锚点仍是长消息，偏移非零", chatAnchorPeekOffset(anchor.anchorMessageHeight, peekPx) > 0)

            // 用本地下标（不换算窗口起点）当数组下标会落到别的消息上——这正是照搬上游补丁的错法。
            if (window.start > 0) {
                assertNotEquals(
                    "total=$total 本地下标不能被当成数组下标：lazy=$lazyIndex start=${window.start}",
                    anchorArrayIndex,
                    globalOfLazy(coordinates, anchor.arrayToLazy(anchorArrayIndex - window.start)),
                )
            }
        }
    }

    @Test
    fun anchorOnTheWindowBoundaryKeepsItsOwnRow() {
        val window = ChatMessageWindowState(initialCount = 1_000)
        window.rebaseHistory(historyStart = 0, totalCount = 1_000)
        window.ensureVisible(480, 1_000)
        val start = window.start
        val coordinates = window.coordinates(1_000)
        val anchor = ChatScrollAnchorState()
        anchor.anchorNextUserMessage(emptyList())
        anchor.onMessagesChanged(messages(1_000))
        anchor.updateWindow(coordinates)

        // 窗口第一条 / 最后一条都是合法锚点，且都换算回自己的全局下标。
        assertEquals(coordinates.topOffset, anchor.arrayToLazy(start))
        assertEquals(start, globalOfLazy(coordinates, anchor.arrayToLazy(start)))
        val last = coordinates.endExclusive - 1
        assertEquals(window.pageSize - 1 + coordinates.topOffset, anchor.arrayToLazy(last))
        assertEquals(last, globalOfLazy(coordinates, anchor.arrayToLazy(last)))
        // 边界外一条不属于这个窗口，必须解析不到行号，而不是借邻居的行号。
        assertEquals(-1, anchor.arrayToLazy(coordinates.endExclusive))
        assertEquals(-1, anchor.arrayToLazy(start - 1))
    }

    @Test
    fun anchorOutsideTheWindowOnlyGetsARowAfterTheWindowFollows() {
        val total = 10_000
        val window = ChatMessageWindowState(initialCount = total)
        window.rebaseHistory(historyStart = 0, totalCount = total)
        window.ensureVisible(4_000, total) // 用户跳到历史中段，窗口停在那里
        val anchor = ChatScrollAnchorState()
        anchor.anchorNextUserMessage(emptyList())
        anchor.onMessagesChanged(messages(total))
        anchor.updateWindow(window.coordinates(total))
        anchor.anchorMessageHeight = 3_600

        // 锚点在最新一条（窗口外）：换算不到行号，锚点不能自己当成 0 去滚。
        assertEquals(-1, anchor.arrayToLazy(total - 1))
        // 窗口跟过去之后，行号与全局下标一致，Peek 偏移仍作用在这条消息上。
        window.ensureVisible(total - 1, total)
        val coordinates = window.coordinates(total)
        anchor.updateWindow(coordinates)
        val lazyIndex = anchor.arrayToLazy(total - 1)
        assertTrue("窗口跟随后锚点必须在窗口内：lazy=$lazyIndex", lazyIndex >= 0)
        assertEquals(total - 1, globalOfLazy(coordinates, lazyIndex))
        assertEquals(3_120, chatAnchorPeekOffset(anchor.anchorMessageHeight, peekPx))
    }

    @Test
    fun trimmedWindowAfterGenerationEndStillResolvesTheSameAnchorMessage() {
        val total = 10_000
        val page = ChatMessageWindowState.DEFAULT_PAGE_SIZE
        val window = ChatMessageWindowState(initialCount = page)
        window.rebaseHistory(historyStart = total - page, totalCount = page)
        val anchor = ChatScrollAnchorState()
        anchor.anchorNextUserMessage(emptyList())

        // 发送：补齐全量，锚点落在新用户消息（全局 10000）。
        window.rebaseHistory(historyStart = 0, totalCount = total + 1)
        window.sync(total + 1, atBottom = true)
        anchor.onMessagesChanged(messages(total + 1))
        anchor.anchorMessageHeight = 3_600
        val fullCoordinates = window.coordinates(total + 1)
        anchor.updateWindow(fullCoordinates)
        val fullLazy = anchor.arrayToLazy(total)
        assertEquals(total, globalOfLazy(fullCoordinates, fullLazy))

        // 生成结束裁回最近一页：换数组但锚点还是同一条消息，行号要重新按新窗口换算。
        window.rebaseHistory(historyStart = total + 1 - page, totalCount = page)
        val trimmed = window.coordinates(page)
        anchor.updateWindow(trimmed)
        val trimmedLazy = anchor.arrayToLazy(page - 1)
        assertTrue("裁剪后锚点应在窗口内：lazy=$trimmedLazy", trimmedLazy >= 0)
        assertEquals(
            "裁剪前后必须解析到同一条全局消息，偏移不能落到邻居上",
            total,
            globalOfLazy(trimmed, trimmedLazy),
        )
        assertEquals(3_120, chatAnchorPeekOffset(anchor.anchorMessageHeight, peekPx))
    }

    private fun globalOfLazy(coordinates: ChatWindowCoordinates, lazyIndex: Int): Int {
        val arrayIndex = lazyIndex - coordinates.topOffset + coordinates.start
        return coordinates.arrayToGlobal(arrayIndex)
    }
}
