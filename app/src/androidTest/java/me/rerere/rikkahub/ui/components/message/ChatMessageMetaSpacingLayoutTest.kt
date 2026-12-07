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
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.ui.a11y.AccessibilityPolicy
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
import kotlin.math.abs

/**
 * 消息元信息垂直节奏的排版回归（2.3.2）。
 *
 * 实机反馈：助手消息「晚安。」下面，正文→操作行、操作行→用量行两段空隙都很大且不等，
 * 整块显得松散、断开；上面用户气泡却贴得很紧。
 *
 * 这里量四件事：
 * 1. 「正文底 → 操作行顶」与「操作行底 → 用量行顶」两段间距相等，且等于规格里的 metaGap；
 * 2. 用户消息和助手消息这两段完全一致，同一会话滚动时节奏统一；
 * 3. 操作行与用量行的命中框不重叠、也不和正文的点击区重叠；
 * 4. 操作图标命中框 ≥ 48dp，200% 字号下间距仍相等且不超阈值。
 */
class ChatMessageMetaSpacingLayoutTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    /** 320dp 窄屏：真机上内容区只会更窄，这是最差情况。 */
    private val narrowWidth = 320.dp

    /** 像素取整留的余量：boundsInRoot 是浮点 dp，48dp 命中框可能量成 47.9。 */
    private val touchSlack = 1f

    private val expectedGapDp = ChatMessageVisualHierarchy
        .specFor(me.rerere.ai.core.MessageRole.ASSISTANT)
        .metaGap.value.value

    private fun label(id: Int): String = context.getString(id)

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

    private fun assistantWithUsage(text: String = "晚安。"): UIMessage {
        val usage = TokenUsage(promptTokens = 168_000, completionTokens = 40, totalTokens = 168_040)
        return UIMessage(
            role = me.rerere.ai.core.MessageRole.ASSISTANT,
            parts = listOf(me.rerere.ai.ui.UIMessagePart.Text(text)),
            usage = usage,
            lastUsage = usage,
            stepCount = 1,
            generationTimeMs = 1_000,
        )
    }

    private fun show(
        message: UIMessage,
        fontScale: Float = 1f,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ) {
        compose.setContent {
            val node = remember { MessageNode(messages = listOf(message)) }
            val settings = remember {
                Settings(
                    displaySetting = DisplaySetting(
                        showDateTimeInMessage = true,
                        showTokenUsage = true,
                    )
                )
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

    private fun assertEvenMetaRhythm(label: String, fontScale: Float) {
        val content = bounds(MESSAGE_CONTENT_TAG)
        val actions = bounds(MESSAGE_ACTION_ROW_TAG)
        val usage = bounds(MESSAGE_USAGE_LINE_TAG)

        val bodyToActions = (actions.top - content.bottom).value
        val actionsToUsage = (usage.top - actions.bottom).value

        // 1. 两段相等
        assertTrue(
            "$label: 正文→操作行 ${bodyToActions}dp 与 操作行→用量行 ${actionsToUsage}dp 不一致（fontScale=$fontScale）",
            abs(bodyToActions - actionsToUsage) <= 1f,
        )
        // 2. 都等于登记的 metaGap（200% 字号只允许精度误差，不允许被行高顶开）
        assertTrue(
            "$label: 间距应等于 metaGap ${expectedGapDp}dp，实际 ${bodyToActions}dp / ${actionsToUsage}dp",
            abs(bodyToActions - expectedGapDp) <= 1f && abs(actionsToUsage - expectedGapDp) <= 1f,
        )
        // 3. 不重叠：操作行不压正文，用量行不压操作行
        assertTrue("$label: 操作行压住了正文", actions.top >= content.bottom - 0.5.dp)
        assertTrue("$label: 用量行压住了操作行", usage.top >= actions.bottom - 0.5.dp)
        // 4. 操作行不越界
        assertTrue("$label: 操作行越出窄屏", actions.left >= (-1).dp && actions.right <= narrowWidth + 1.dp)
        assertTrue("$label: 用量行越出窄屏", usage.left >= (-1).dp && usage.right <= narrowWidth + 1.dp)

        // 5. 每枚操作图标的命中框 ≥ 48dp（2.3.2 从 40dp 提上来）
        listOf(R.string.copy, R.string.regenerate, R.string.more_options).forEach { id ->
            val icon = compose.onNodeWithContentDescription(label(id)).getUnclippedBoundsInRoot()
            val w = (icon.right - icon.left).value
            val h = (icon.bottom - icon.top).value
            assertTrue(
                "$label: ${label(id)} 命中框 ${w}x${h}dp 小于 ${AccessibilityPolicy.MIN_TOUCH_TARGET_DP}dp",
                w >= AccessibilityPolicy.MIN_TOUCH_TARGET_DP - touchSlack &&
                    h >= AccessibilityPolicy.MIN_TOUCH_TARGET_DP - touchSlack,
            )
            assertTrue(
                "$label: ${label(id)} 命中框与用量行重叠",
                icon.bottom <= usage.top + 0.5.dp,
            )
        }
    }

    @Test
    fun assistantMessageHasEvenMetaRhythm() {
        show(assistantWithUsage())
        assertEvenMetaRhythm("助手消息", 1f)
    }

    @Test
    fun userMessageHasTheSameRhythm() {
        // 用户消息没有用量行：本文断言「正文→操作行」这一段的实际值，与助手消息对齐
        show(UIMessage.user("睡觉"))
        val content = bounds(MESSAGE_CONTENT_TAG)
        val actions = bounds(MESSAGE_ACTION_ROW_TAG)
        val bodyToActions = (actions.top - content.bottom).value
        assertTrue(
            "用户消息的 正文→操作行 应为 ${expectedGapDp}dp，实际 ${bodyToActions}dp",
            abs(bodyToActions - expectedGapDp) <= 1f,
        )
    }

    @Test
    fun assistantMessageHoldsAt200PercentFontScale() {
        show(assistantWithUsage(), fontScale = 2f)
        assertEvenMetaRhythm("助手消息 200%", 2f)
    }

    @Test
    fun userMessageHoldsAt200PercentFontScale() {
        show(UIMessage.user("睡觉"), fontScale = 2f)
        val content = bounds(MESSAGE_CONTENT_TAG)
        val actions = bounds(MESSAGE_ACTION_ROW_TAG)
        val bodyToActions = (actions.top - content.bottom).value
        assertTrue(
            "用户消息 200% 的 正文→操作行 应为 ${expectedGapDp}dp，实际 ${bodyToActions}dp",
            abs(bodyToActions - expectedGapDp) <= 1f,
        )
    }

    @Test
    fun assistantMessageHoldsInRtl() {
        show(assistantWithUsage(), layoutDirection = LayoutDirection.Rtl)
        assertEvenMetaRhythm("助手消息 RTL", 1f)
    }

    @Test
    fun userMessageHoldsInRtl() {
        show(UIMessage.user("睡觉"), layoutDirection = LayoutDirection.Rtl)
        val content = bounds(MESSAGE_CONTENT_TAG)
        val actions = bounds(MESSAGE_ACTION_ROW_TAG)
        val bodyToActions = (actions.top - content.bottom).value
        assertTrue(
            "用户消息 RTL 的 正文→操作行 应为 ${expectedGapDp}dp，实际 ${bodyToActions}dp",
            abs(bodyToActions - expectedGapDp) <= 1f,
        )
    }
}
