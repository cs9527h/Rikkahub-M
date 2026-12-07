package me.rerere.rikkahub.ui.components.message

import me.rerere.ai.core.MessageRole
import me.rerere.rikkahub.ui.theme.RmChatTokens
import me.rerere.rikkahub.ui.theme.RmSpacingTokens
import me.rerere.rikkahub.ui.theme.RmSpace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 元信息垂直节奏的契约（2.3.2）。
 *
 * 实机反馈：助手消息「正文 → 操作行」和「操作行 → 用量行」两段空隙一大一小，
 * 同一条消息看起来是断开的。这里把口径钉死：
 * 1. 两段共用同一档间距 token（[RmSpacingTokens.messageMetaGap]），且与消息内容之间的
 *    [RmSpacingTokens.messageVertical] 同值——左右两边不能一个 4dp 一个 0dp；
 * 2. 操作行命中框 ≥ 48dp（此前 40dp 不达标），用量行命中框 40dp + 顶对齐，
 *    多出来的空白全部落在文字下方，不再抬高两段之间的空隙；
 * 3. 间距只允许来自 token 与命中框内缩，禁止用负偏移/额外 padding 硬挤。
 */
class ChatMessageMetaSpacingContractTest {

    private val spacing = RmSpacingTokens()
    private val chat = RmChatTokens()

    @Test
    fun metaGapIsZeroBecauseTheHitBoxesCarryTheWhitespace() {
        // 视觉留白来自命中框内缩（48dp 框里的 18dp 图标 / 40dp 框里顶对齐的小字），
        // 结构间距再叠一层就会变成「框内留白 + padding」，并把最后一条消息的操作行撑高。
        assertEquals(RmSpace.None, chat.messageMetaGap)
        assertEquals(
            "两段间距必须是同一档，否则同一条消息会一边紧一边松",
            chat.messageMetaGap,
            ChatMessageVisualHierarchy.specFor(MessageRole.ASSISTANT).metaGap,
        )
        assertEquals(
            "用户消息与助手消息共用同一档",
            ChatMessageVisualHierarchy.specFor(MessageRole.ASSISTANT).metaGap,
            ChatMessageVisualHierarchy.specFor(MessageRole.USER).metaGap,
        )
    }

    @Test
    fun specRegistersTheMeasuredValues() {
        val assistant = ChatMessageVisualHierarchy.specFor(MessageRole.ASSISTANT)
        val user = ChatMessageVisualHierarchy.specFor(MessageRole.USER)

        assertEquals(chat.messageMetaGap, assistant.metaGap)
        assertEquals("用户消息与助手消息的这块间距必须一致", assistant.metaGap, user.metaGap)
        assertEquals("操作行命中框按 AccessibilityPolicy 提到 48dp", 48, assistant.metaActionTargetDp)
        assertEquals(48, user.metaActionTargetDp)
        assertEquals("用量行命中框 40dp：16dp 小字上下各 16dp 的空白正是旧的空档来源", 40, assistant.metaUsageTargetDp)
    }

    @Test
    fun layoutSourcesKeepTheSingleSourceOfTruth() {
        val chatMessage = source("ui/components/message/ChatMessage.kt")
        assertTrue(
            "操作行与用量行之间必须用规格里的 metaGap 显式给出间距",
            chatMessage.contains("Spacer(Modifier.height(visual.metaGap.value))"),
        )
        assertTrue(
            "元信息块内部不允许再出现按角色分支的间距常量",
            chatMessage.contains("ChatMessageMetaBlock(visual = visual)"),
        )

        val actions = source("ui/components/message/ChatMessageActions.kt")
        assertTrue(
            "操作按钮的命中框必须来自 AccessibilityPolicy，不能写 40.dp",
            actions.contains("modifier.size(AccessibilityPolicy.MIN_TOUCH_TARGET_DP.dp)"),
        )
        assertTrue(
            "操作按钮不能再出现被压到 48dp 以下的容器尺寸",
            actions.contains("LocalMinimumInteractiveComponentSize provides 0.dp"),
        )

        val nerd = source("ui/components/message/ChatMessageNerdLine.kt")
        assertTrue(
            "用量行命中框高度必须来自 META_USAGE_TARGET_DP",
            nerd.contains("minHeight = META_USAGE_TARGET_DP.dp"),
        )
        assertTrue(
            "用量行内容必须顶对齐，否则下方空隙会被顶到底部",
            nerd.contains("contentAlignment = Alignment.TopStart"),
        )

        listOf(chatMessage, actions, nerd).forEachIndexed { index, text ->
            assertTrue(
                "第 $index 个文件不允许用负偏移硬挤间距",
                !text.contains("offset(y = -") && !text.contains("offset(y = (-"),
            )
        }
        assertTrue(
            "元信息间距不允许写裸 dp 常量",
            !chatMessage.contains("height(4.dp)"),
        )
    }

    private fun source(relative: String): String =
        File("src/main/java/me/rerere/rikkahub/$relative").readText()
}
