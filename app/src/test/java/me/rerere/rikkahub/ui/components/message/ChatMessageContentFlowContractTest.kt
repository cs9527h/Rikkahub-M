package me.rerere.rikkahub.ui.components.message

import me.rerere.ai.core.MessageRole
import me.rerere.rikkahub.ui.theme.RmChatTokens
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 正文块必须是按顺序竖排的（2.3.3）。
 *
 * 2.3.2 为了给正文块挂测试标记，把它裹进了单槽 `Box`；而 `MessagePartsBlock` 会把
 * 「思考条 / 正文 / 工具卡片」当作多个兄弟节点发到同一个槽位，于是全部叠在左上角，
 * 实机上就是「思考了 0.4 秒」直接压住正文第一行。
 *
 * 这个契约挡住两件事：
 * 1. 正文块不能再退回单槽容器（Box / 单 child 包装），否则立刻判红；
 * 2. 正文块内部段间距必须走规格登记值 `contentBlockGap`，不允许就地写魔数，
 *    也不允许把它压到 0 —— 间距可以紧，但「先保证不重叠」不可协商。
 */
class ChatMessageContentFlowContractTest {

    private fun source(path: String): String = File("src/main/java/me/rerere/rikkahub/ui/components/message/$path").readText()

    private val chatMessage by lazy { source("ChatMessage.kt") }
    private val hierarchy by lazy { source("ChatMessageVisualHierarchy.kt") }
    private val reasoning by lazy { source("ChatMessageReasoning.kt") }
    private val tokens by lazy { File("src/main/java/me/rerere/rikkahub/ui/theme/RmTokens.kt").readText() }

    @Test
    fun contentBlockIsAFlowColumnNotASingleSlotBox() {
        assertFalse(
            "正文块又退回单槽 Box，思考条会再次压住正文：ChatMessage.kt 里出现 Box + MESSAGE_CONTENT_TAG",
            chatMessage.contains("Box(modifier = Modifier.testTag(MESSAGE_CONTENT_TAG))"),
        )
        assertTrue(
            "正文块应为带 testTag 的 Column",
            chatMessage.contains("modifier = Modifier.testTag(MESSAGE_CONTENT_TAG),"),
        )
        assertTrue(
            "正文块必须按规格登记值竖排：verticalArrangement = Arrangement.spacedBy(visual.contentBlockGap.value)",
            chatMessage.contains("verticalArrangement = Arrangement.spacedBy(visual.contentBlockGap.value)"),
        )
    }

    @Test
    fun specRegistersTheContentGapAndTheFlowInvariant() {
        assertTrue(hierarchy.contains("val contentBlockGap: RmSpace"))
        assertTrue(hierarchy.contains("val contentBlocksFlowVertically: Boolean"))
        assertTrue(hierarchy.contains("contentBlockGap = chat.contentBlockGap"))
        assertTrue(hierarchy.contains("contentBlocksFlowVertically = true"))
    }

    @Test
    fun contentGapIsNonZeroBecauseOverlapBeatsCompactness() {
        assertTrue("RmTokens 里 contentBlockGap 应为 RmSpace 且非 None", RmChatTokens().contentBlockGap.value.value > 0f)
        val gapLine = tokens.lines().firstOrNull { it.contains("val contentBlockGap: RmSpace =") }
        assertTrue("RmTokens.kt 里应有 contentBlockGap 的登记值", gapLine != null)
        assertFalse(
            "contentBlockGap 不能是 RmSpace.None：0 间距会让兄弟节点贴到同一 y，先保证不重叠再谈紧凑",
            gapLine!!.contains("RmSpace.None"),
        )
    }

    @Test
    fun reasoningLabelCarriesTheMeasurementTag() {
        assertTrue(reasoning.contains("MESSAGE_REASONING_LABEL_TAG"))
        assertTrue(reasoning.contains("Modifier.testTag(MESSAGE_REASONING_LABEL_TAG)"))
    }

    @Test
    fun assistantAndUserSpecsShareTheSameContentRhythm() {
        val assistant = ChatMessageVisualHierarchy.specFor(MessageRole.ASSISTANT)
        val user = ChatMessageVisualHierarchy.specFor(MessageRole.USER)
        assertTrue("助手消息正文块必须是竖排", assistant.contentBlocksFlowVertically)
        assertTrue("用户消息正文块必须是竖排", user.contentBlocksFlowVertically)
        assertTrue(
            "用户/助手两套规格的 contentBlockGap 必须一致，否则滚动时节奏断裂",
            assistant.contentBlockGap == user.contentBlockGap,
        )
        assertTrue("contentBlockGap 必须 > 0", assistant.contentBlockGap.value.value > 0f)
    }
}
