package me.rerere.rikkahub.ui.components.message

import androidx.compose.ui.Alignment
import me.rerere.ai.core.MessageRole
import me.rerere.rikkahub.ui.theme.RmChatTokens
import me.rerere.rikkahub.ui.theme.RmSpace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-013：聊天消息区的视觉层级。
 *
 * 断言的是「层级关系」而不是像素：谁是内容、谁是操作、谁是元信息，谁靠哪边、缩进多少、
 * 时间戳在按钮行的上面还是下面。这些都是纯数据，JVM 单测直接跑，不需要模拟器。
 *
 * 红线：不引入上游「钉住用户消息」这类行为，所以这里也不断言任何吸顶/固定语义。
 */
class ChatMessageVisualHierarchyTest {

    private val chat = RmChatTokens()

    @Test
    fun everyRoleHasAVisualSpec() {
        MessageRole.entries.forEach { role ->
            val spec = ChatMessageVisualHierarchy.specFor(role, chat)
            assertEquals("每层只出现一次", spec.layerOrder.distinct(), spec.layerOrder)
            assertEquals(
                "三层必须都在：内容 / 操作 / 元信息",
                setOf(ChatMessageLayer.Content, ChatMessageLayer.Actions, ChatMessageLayer.Meta),
                spec.layerOrder.toSet(),
            )
        }
    }

    @Test
    fun userMessagesAlignRightAndKeepTheStartInset() {
        val user = ChatMessageVisualHierarchy.specFor(MessageRole.USER, chat)
        assertEquals(ChatContentAlignment.End, user.contentAlignment)
        assertEquals(Alignment.End, user.horizontalAlignment)
        assertTrue("用户消息的操作区跟随内容边", user.actionsFollowContentEdge)
        assertEquals("用户气泡左侧留白要取 token，不再写死 24dp", chat.userContentStartInset, user.contentStartInset)
        assertTrue("留白必须大于 0，否则用户消息会顶满整行", user.contentStartInset.dp > 0)
    }

    @Test
    fun assistantAndToolMessagesAlignLeftWithoutInset() {
        listOf(MessageRole.ASSISTANT, MessageRole.SYSTEM, MessageRole.TOOL).forEach { role ->
            val spec = ChatMessageVisualHierarchy.specFor(role, chat)
            assertEquals("$role 应该左对齐", ChatContentAlignment.Start, spec.contentAlignment)
            assertEquals(Alignment.Start, spec.horizontalAlignment)
            assertFalse("$role 的操作区不跟随 End 边", spec.actionsFollowContentEdge)
            assertEquals("$role 内容块不加起始留白", RmSpace.None, spec.contentStartInset)
        }
    }

    @Test
    fun contentIsStrongestAndMetaIsWeakest() {
        val order = ChatMessageVisualHierarchy.layerOrder
        // 内容必须在最前面（第一眼看到的是正文，不是按钮也不是时间）
        assertEquals(ChatMessageLayer.Content, order.first())
        // 元信息必须最后（强度上）：它是参考信息，不能抢在操作前面；位置已并进操作行
        assertEquals(ChatMessageLayer.Meta, order.last())
        assertTrue(
            "操作层要排在元信息之前：${order.indexOf(ChatMessageLayer.Actions)} < ${order.indexOf(ChatMessageLayer.Meta)}",
            ChatMessageVisualHierarchy.indexOf(ChatMessageLayer.Actions) <
                ChatMessageVisualHierarchy.indexOf(ChatMessageLayer.Meta),
        )
        // 下标必须连续且唯一，避免出现「同一层两票」
        assertEquals(listOf(0, 1, 2), order.map { ChatMessageVisualHierarchy.indexOf(it) }.sorted())
    }

    @Test
    fun metaSharesTheActionRowAndSitsOnTheOutwardEdge() {
        // 2.3.1：时间戳不再独占一层，改成操作行里的外侧端。用户在最右、助手在最左，互为镜像。
        MessageRole.entries.forEach { role ->
            assertEquals(
                "$role 的时间戳必须并进操作行",
                ChatMetaPlacement.InlineWithActionsAtOutwardEdge,
                ChatMessageVisualHierarchy.specFor(role, chat).metaPlacement,
            )
        }
        val user = ChatMessageVisualHierarchy.specFor(MessageRole.USER, chat)
        val assistant = ChatMessageVisualHierarchy.specFor(MessageRole.ASSISTANT, chat)
        assertTrue("用户消息：图标在左，时间贴最右", user.metaTrailsActions)
        assertFalse("助手消息：时间贴最左，图标在右", assistant.metaTrailsActions)
        assertTrue("两侧互为镜像", user.metaTrailsActions != assistant.metaTrailsActions)
    }

    @Test
    fun bothSidesShareTheSameParagraphGap() {
        // 同角色拆成多个气泡时，两侧段间距必须一致，否则用户在两侧看到两种节奏
        val user = ChatMessageVisualHierarchy.specFor(MessageRole.USER, chat)
        val assistant = ChatMessageVisualHierarchy.specFor(MessageRole.ASSISTANT, chat)
        assertEquals(chat.bubbleParagraphGap, user.paragraphGap)
        assertEquals(chat.bubbleParagraphGap, assistant.paragraphGap)
        assertTrue(
            "段间距不能大于用户气泡的起始留白，否则分组节奏会压过消息层级",
            chat.bubbleParagraphGap.dp <= chat.userContentStartInset.dp,
        )
    }

    @Test
    fun specIsDeterministicAndTokenDriven() {
        val custom = chat.copy(userContentStartInset = RmSpace.Huge, bubbleParagraphGap = RmSpace.Sm)
        val spec = ChatMessageVisualHierarchy.specFor(MessageRole.USER, custom)
        // 换 token 就换规格：证明组件里的数值真的只有一个来源
        assertEquals(RmSpace.Huge, spec.contentStartInset)
        assertEquals(RmSpace.Sm, spec.paragraphGap)
        // 同样的入参两次结果一致
        assertEquals(spec, ChatMessageVisualHierarchy.specFor(MessageRole.USER, custom))
    }
}
