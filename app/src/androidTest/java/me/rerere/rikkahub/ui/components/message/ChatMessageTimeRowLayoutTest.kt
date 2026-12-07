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
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.R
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
import kotlin.math.abs

/**
 * 消息时间戳与操作图标的同排回归（2.3.1 消息时间排版纠偏）。
 *
 * 实机反馈：时间「01:25」单独渲染在复制 / 重新生成 / 更多下方，气泡、图标行、时间三层堆叠，
 * 一条短消息下面悬着一行孤零零的时间。
 *
 * 这里量三件事：
 * 1. 时间与图标行垂直居中对齐（差值不超过半个图标高度，200% 字号下仍然对齐）；
 * 2. 时间贴在操作行的外侧端：用户消息在右、助手消息在左，左右互为镜像；RTL 下同一套规则镜像；
 * 3. 时间与每个图标的触控区域不重叠，也不会越出 320dp 窄屏。
 */
class ChatMessageTimeRowLayoutTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    /** 320dp 窄屏：ChatPage 在真机上给内容留的宽度只会更少，所以这是最差情况。 */
    private val narrowWidth = 320.dp

    private fun label(id: Int): String = context.getString(id)

    /** 菜单里没有可用的朗读 provider，避免 Speak 项随环境变化 */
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

    private fun show(
        message: UIMessage,
        fontScale: Float = 1f,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ) {
        compose.setContent {
            val node = remember { MessageNode(messages = listOf(message)) }
            val settings = remember {
                Settings(displaySetting = DisplaySetting(showDateTimeInMessage = true))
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

    private fun timeBounds() = compose
        .onNodeWithTag(MESSAGE_TIME_STAMP_TAG, useUnmergedTree = true)
        .getUnclippedBoundsInRoot()

    private fun iconBounds() = listOf(
        label(R.string.copy),
        label(R.string.regenerate),
        label(R.string.more_options),
    ).map { description ->
        compose.onNodeWithContentDescription(description).getUnclippedBoundsInRoot()
    }

    private fun assertTimeSharesTheActionRow(
        isUser: Boolean,
        fontScale: Float,
        rtl: Boolean = false,
    ) {
        val time = timeBounds()
        val icons = iconBounds()

        // 1. 垂直居中：时间和第一枚图标同处一行
        val iconHeight = (icons.first().bottom - icons.first().top).value
        val centerDelta = abs(
            ((time.top + time.bottom).value / 2f) - ((icons.first().top + icons.first().bottom).value / 2f)
        )
        assertTrue(
            "时间与图标行不在同一行（中心差 ${centerDelta}dp，图标高 ${iconHeight}dp，fontScale=$fontScale）",
            centerDelta <= iconHeight / 2f,
        )

        // 2. 横向：时间在外侧端，且与每枚图标的触控区域都不相交
        val timeIsTrailing = isUser != rtl
        if (timeIsTrailing) {
            icons.forEach { icon ->
                assertTrue(
                    "图标应全部在时间左侧：icon.right=${icon.right} time.left=${time.left}",
                    icon.right <= time.left,
                )
            }
            assertTrue(
                "时间应贴到操作行最右：time.right=${time.right}，界宽=$narrowWidth",
                time.right >= narrowWidth - 16.dp,
            )
        } else {
            icons.forEach { icon ->
                assertTrue(
                    "时间应在所有图标左侧：time.right=${time.right} icon.left=${icon.left}",
                    time.right <= icon.left,
                )
            }
            assertTrue(
                "时间应贴到操作行最左：time.left=${time.left}",
                time.left <= 16.dp,
            )
        }

        // 3. 不越界
        assertTrue(
            "时间越出 320dp 窄屏：${time.left}..${time.right}",
            time.left >= (-1).dp && time.right <= narrowWidth + 1.dp,
        )
    }

    @Test
    fun userMessageKeepsTimeOnTheActionRow() {
        val message = UIMessage.user("睡觉")
        show(message)
        assertTimeSharesTheActionRow(isUser = true, fontScale = 1f)
    }

    @Test
    fun assistantMessageKeepsTimeOnTheActionRow() {
        show(UIMessage.assistant("晚安。"))
        assertTimeSharesTheActionRow(isUser = false, fontScale = 1f)
    }

    @Test
    fun userMessageHoldsAt200PercentFontScale() {
        val message = UIMessage.user("睡觉")
        show(message, fontScale = 2f)
        assertTimeSharesTheActionRow(isUser = true, fontScale = 2f)
    }

    @Test
    fun assistantMessageHoldsAt200PercentFontScale() {
        show(UIMessage.assistant("晚安。"), fontScale = 2f)
        assertTimeSharesTheActionRow(isUser = false, fontScale = 2f)
    }

    @Test
    fun userMessageMirrorsInRtl() {
        val message = UIMessage.user("睡觉")
        show(message, fontScale = 2f, layoutDirection = LayoutDirection.Rtl)
        // RTL 下用户消息靠左，时间同样落在靠左的外侧端，图标在它的右边
        assertTimeSharesTheActionRow(isUser = true, fontScale = 2f, rtl = true)
    }

    @Test
    fun assistantMessageMirrorsInRtl() {
        show(UIMessage.assistant("晚安。"), fontScale = 2f, layoutDirection = LayoutDirection.Rtl)
        assertTimeSharesTheActionRow(isUser = false, fontScale = 2f, rtl = true)
    }
}
