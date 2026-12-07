package me.rerere.rikkahub.ui.components.message

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalTTSState
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.hooks.CustomTtsState
import me.rerere.tts.model.PlaybackState
import me.rerere.ui.toast.rememberToasterState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds

/**
 * 思考条不允许压住正文的排版回归（2.3.3）。
 *
 * 实机反馈（2.3.2）：助手消息正文第一行「累就对了，都快一点半了。」被「💡 思考了 0.4 秒」直接盖住，
 * 两层文字同 y 叠字；下一条「嗯，睡吧。」同样被「思考了 0.2 秒」压住。
 * 根因是正文块被裹进单槽 Box，思考条、正文、工具卡片这些兄弟节点全叠在左上角。
 *
 * 这里量的是几何事实，不是「看起来还行」：
 * 1. 思考条标签的矩形底边 ≤ 正文第一块顶边（不相交）；
 * 2. 多段正文（空行分段）两块之间不相交；
 * 3. 展开思考条后整体下移，正文顶边只往下走、不回跳，且仍不相交；
 * 4. 用户消息、200% 字号、RTL、流式增长（loading）四种状态同样不重叠。
 */
class ChatMessageReasoningOverlapTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    /** 320dp 窄屏最差情况。 */
    private val narrowWidth = 320.dp

    /** boundsInRoot 是浮点 dp，取整允许 0.5dp 余量。 */
    private val slack = 0.5f

    private val firstParagraph = "累就对了，都快一点半了。"
    private val secondParagraph = "今天从下午一直折腾到这会儿，装系统、摸触控板，你一天没歇。"

    private class SilentTtsState : CustomTtsState {
        override val isAvailable: StateFlow<Boolean> = MutableStateFlow(false)
        override val isSpeaking: StateFlow<Boolean> = MutableStateFlow(false)
        override val error: StateFlow<String?> = MutableStateFlow(null)
        override val currentChunk: StateFlow<Int> = MutableStateFlow(0)
        override val totalChunks: StateFlow<Int> = MutableStateFlow(0)
        override val playbackState: StateFlow<PlaybackState> = MutableStateFlow(PlaybackState())
        override fun speak(text: String, flushCalled: Boolean) = Unit
        override fun stop() = Unit
        override fun pause() = Unit
        override fun resume() = Unit
        override fun skipNext() = Unit
        override fun fastForward(ms: Long) = Unit
        override fun setSpeed(speed: Float) = Unit
        override fun cleanup() = Unit
    }

    /** 带思考条 + 两段正文（空行分段）的助手消息。 */
    private fun assistantWithReasoning(
        finished: Boolean = true,
        second: Boolean = true,
    ): UIMessage {
        val now = Clock.System.now()
        val parts = buildList {
            add(
                UIMessagePart.Reasoning(
                    reasoning = "他说累，我先接住情绪，别给建议。",
                    createdAt = now - 400.milliseconds,
                    finishedAt = if (finished) now else null,
                )
            )
            add(UIMessagePart.Text(firstParagraph))
            if (second) add(UIMessagePart.Text(secondParagraph))
        }
        return UIMessage(role = MessageRole.ASSISTANT, parts = parts)
    }

    private fun show(
        message: UIMessage,
        loading: Boolean = false,
        fontScale: Float = 1f,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ) {
        compose.setContent {
            val node = remember(message, loading) {
                MessageNode(messages = listOf(message), selectIndex = 0, isFavorite = false)
            }
            val settings = remember {
                Settings(displaySetting = DisplaySetting(showDateTimeInMessage = false, showTokenUsage = false))
            }
            val ttsState = remember { SilentTtsState() }
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = fontScale),
                LocalLayoutDirection provides layoutDirection,
                LocalSettings provides settings,
                LocalToaster provides rememberToasterState(),
                LocalNavController provides remember { Navigator(mutableListOf()) },
                LocalTTSState provides ttsState,
            ) {
                MaterialExpressiveTheme {
                    Box(modifier = Modifier.width(narrowWidth)) {
                        ChatMessage(
                            node = node,
                            lastMessage = true,
                            onFork = {},
                            onRegenerate = {},
                            onEdit = {},
                            onQuote = {},
                            onShare = {},
                            onDelete = {},
                            onUpdate = {},
                        )
                    }
                }
            }
        }
    }

    private fun bounds(tag: String) = compose
        .onNodeWithTag(tag, useUnmergedTree = true)
        .getUnclippedBoundsInRoot()

    private fun textBounds(text: String) = compose
        .onNodeWithText(text, substring = true, useUnmergedTree = true)
        .getUnclippedBoundsInRoot()

    /** 核心断言：思考条不与正文相交，且正文两块之间也不相交。 */
    private fun assertNoTextIsCovered(label: String, expectSecond: Boolean = true): Pair<Float, Float> {
        val reasoning = bounds(MESSAGE_REASONING_LABEL_TAG)
        val content = bounds(MESSAGE_CONTENT_TAG)
        val first = textBounds(firstParagraph)

        assertTrue(
            "$label: 思考条底 ${reasoning.bottom.value}dp 压住了正文首行顶 ${first.top.value}dp（重叠 ${(reasoning.bottom - first.top).value}dp）",
            reasoning.bottom <= first.top + 0.5.dp,
        )
        assertTrue(
            "$label: 正文首行顶 ${first.top.value}dp 在正文块顶 ${content.top.value}dp 之上",
            first.top >= content.top - 0.5.dp,
        )
        assertTrue(
            "$label: 正文首行越出窄屏",
            first.left >= (-1).dp && first.right <= narrowWidth + 1.dp,
        )
        if (expectSecond) {
            val second = textBounds(secondParagraph)
            assertTrue(
                "$label: 第二段顶 ${second.top.value}dp 压住第一段底 ${first.bottom.value}dp",
                second.top >= first.bottom - 0.5.dp,
            )
        }
        return reasoning.bottom.value to first.top.value
    }

    @Test
    fun assistantReasoningDoesNotCoverTheBody() {
        show(assistantWithReasoning())
        assertNoTextIsCovered("助手消息")
    }

    @Test
    fun expandingReasoningPushesTheBodyDownWithoutOverlap() {
        show(assistantWithReasoning())
        val (_, topBefore) = assertNoTextIsCovered("折叠态")

        compose.onNodeWithTag(MESSAGE_REASONING_LABEL_TAG, useUnmergedTree = true).performClick()
        compose.waitForIdle()

        val (_, topAfter) = assertNoTextIsCovered("展开态")
        assertTrue(
            "展开思考条后正文顶应从 ${topBefore}dp 下移到更下面，实际 ${topAfter}dp（发生跳位）",
            topAfter > topBefore + 1f,
        )
    }

    @Test
    fun assistantReasoningHoldsAt200PercentFontScale() {
        show(assistantWithReasoning(), fontScale = 2f)
        assertNoTextIsCovered("助手消息 200%")
        compose.onNodeWithTag(MESSAGE_REASONING_LABEL_TAG, useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertNoTextIsCovered("助手消息 200% 展开")
    }

    @Test
    fun assistantReasoningHoldsInRtl() {
        show(assistantWithReasoning(), layoutDirection = LayoutDirection.Rtl)
        assertNoTextIsCovered("助手消息 RTL")
    }

    @Test
    fun streamingMessageKeepsTheBodyBelowTheReasoning() {
        // 流式中：思考已结束、正文在追加，操作行尚未出现；正文不得被思考条盖住
        show(assistantWithReasoning(finished = true, second = false), loading = true)
        assertNoTextIsCovered("流式增长", expectSecond = false)
    }

    @Test
    fun userMessageBlocksNeverOverlap() {
        show(UIMessage.user("睡觉"))
        val content = bounds(MESSAGE_CONTENT_TAG)
        val text = textBounds("睡觉")
        assertTrue(
            "用户消息: 正文顶 ${text.top.value}dp 在正文块顶 ${content.top.value}dp 之上",
            text.top >= content.top - 0.5.dp,
        )
        assertTrue(
            "用户消息: 正文底 ${text.bottom.value}dp 越出正文块底 ${content.bottom.value}dp",
            text.bottom <= content.bottom + 0.5.dp,
        )
    }
}
