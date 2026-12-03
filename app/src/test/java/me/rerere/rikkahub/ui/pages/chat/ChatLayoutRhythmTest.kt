package me.rerere.rikkahub.ui.pages.chat

import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmSpacingTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-013：聊天布局的纵向节奏。
 *
 * 视觉层级靠间距差表达：同角色连续消息成组贴紧，角色切换拉开。
 * 这里断言的是映射关系本身（纯函数），滚动与锚点行为不在这个用例的范围内。
 */
class ChatLayoutRhythmTest {

    private val spacing = RmSpacingTokens()

    @Test
    fun sameActorMessagesStayInOneGroup() {
        ChatMessageActor.entries.forEach { actor ->
            assertEquals(
                "$actor 连续发言应贴紧成组",
                spacing.messageSameRoleGap,
                ChatLayoutRhythm.gapAbove(actor, actor, spacing),
            )
        }
    }

    @Test
    fun actorChangeOpensTheGap() {
        ChatMessageActor.entries.forEach { previous ->
            ChatMessageActor.entries.filter { it != previous }.forEach { current ->
                assertEquals(
                    "$previous -> $current 换人说话要拉开距离",
                    spacing.messageRoleChangeGap,
                    ChatLayoutRhythm.gapAbove(previous, current, spacing),
                )
            }
        }
    }

    @Test
    fun firstItemDoesNotAddGap() {
        // 第一项的顶部留白由 LazyColumn 的 contentPadding 负责，item 自己不再加
        ChatMessageActor.entries.forEach { actor ->
            assertEquals(
                RmSpace.None,
                ChatLayoutRhythm.gapAbove(previous = null, current = actor, spacing = spacing),
            )
        }
    }

    @Test
    fun groupingGapIsAlwaysSmallerThanActorChangeGap() {
        ChatMessageActor.entries.forEach { a ->
            ChatMessageActor.entries.forEach { b ->
                assertTrue(
                    "同组间距必须小于角色切换间距，否则分组看不出来",
                    ChatLayoutRhythm.gapAbove(a, a, spacing).dp < ChatLayoutRhythm.gapAbove(a, b, spacing).dp ||
                        a == b,
                )
            }
        }
    }
}
