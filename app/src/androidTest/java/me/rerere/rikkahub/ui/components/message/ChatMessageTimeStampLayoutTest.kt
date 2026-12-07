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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.abs
import kotlinx.datetime.toKotlinLocalDateTime

/**
 * 时间戳单行的排版回归（2.3.4）。
 *
 * 实机：跨天消息的完整年月日折成「2026年12月7日 / 14:56:07」两行，操作行被撑高，
 * 三个图标上下不齐。这里量的是几何与文本布局事实：
 * 1. `lineCount == 1`，且控件高度就是单行文本高度（不是两行行高）；
 * 2. 图标命中框 ≥ 48dp，且与时间垂直居中同一条中线（差 ≤ 1dp）；
 * 3. 320dp 窄屏 + 200% 字号 + LTR/RTL 都不换行、不越界；
 * 4. 今天 / 昨天 / 跨年三种输入都覆盖，跨年那条必须降级而不是折行。
 */
class ChatMessageTimeStampLayoutTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val narrowWidth = 320.dp
    private val slack = 1f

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

    private fun assistantAt(createdAt: kotlinx.datetime.LocalDateTime): UIMessage = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = listOf(UIMessagePart.Text("累就对了，都快一点半了。")),
        createdAt = createdAt,
    )

    private fun userAt(createdAt: kotlinx.datetime.LocalDateTime): UIMessage = UIMessage(
        role = MessageRole.USER,
        parts = listOf(UIMessagePart.Text("睡觉")),
        createdAt = createdAt,
    )

    private fun show(
        message: UIMessage,
        fontScale: Float = 1f,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ) {
        compose.setContent {
            val node = remember(message) { MessageNode(messages = listOf(message), selectIndex = 0) }
            val settings = remember {
                Settings(displaySetting = DisplaySetting(showDateTimeInMessage = true, showTokenUsage = false))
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

    private fun timeLayout(label: String): Pair<TextLayoutResult, androidx.compose.ui.unit.DpRect> {
        val node = compose.onNodeWithTag(MESSAGE_TIME_STAMP_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        val action = runCatching { node.config[SemanticsActions.GetTextLayoutResult].action }.getOrNull()
        assertTrue("$label: 时间控件没有文本布局信息，无法断言行数", action != null)
        action!!.invoke(results)
        assertTrue("$label: 取不到文本布局结果", results.isNotEmpty())
        return results.first() to compose
            .onNodeWithTag(MESSAGE_TIME_STAMP_TAG, useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
    }

    private fun assertSingleLineRow(
        label: String,
        role: MessageRole,
        layoutDirection: LayoutDirection,
        fontScale: Float,
    ) {
        val (layout, bounds) = timeLayout(label)
        assertEquals("$label: 时间必须是单行（fontScale=$fontScale）", 1, layout.lineCount)
        // 文本布局高（px）换算成 dp，与控件边界同口径比较：控件高必须等于单行文本高
        val textHeightDp = with(compose.density) { layout.size.height.toDp() }
        val boxHeightDp = bounds.bottom - bounds.top
        assertTrue(
            "$label: 控件高 $boxHeightDp 应等于单行文本高 $textHeightDp",
            abs((boxHeightDp - textHeightDp).value) <= 1f,
        )


        val row = compose.onNodeWithTag(MESSAGE_ACTION_ROW_TAG, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val icons = listOf(R.string.copy, R.string.regenerate, R.string.more_options).map { id ->
            compose.onNodeWithContentDescription(context.getString(id)).getUnclippedBoundsInRoot()
        }
        icons.forEach { icon ->
            val w = (icon.right - icon.left).value
            val h = (icon.bottom - icon.top).value
            assertTrue(
                "$label: 图标命中框 ${w}x${h}dp 小于 ${AccessibilityPolicy.MIN_TOUCH_TARGET_DP}dp",
                w >= AccessibilityPolicy.MIN_TOUCH_TARGET_DP - slack &&
                    h >= AccessibilityPolicy.MIN_TOUCH_TARGET_DP - slack,
            )
            // 图标中线与时间中线重合：证明整行是单行高、上下对称内缩，而不是被两行文字顶歪
            val iconCenterY = (icon.top + icon.bottom) / 2
            val timeCenterY = (bounds.top + bounds.bottom) / 2
            assertTrue(
                "$label: 图标中线 $iconCenterY 与时间中线 $timeCenterY 不齐",
                abs((iconCenterY - timeCenterY).value) <= 1f,
            )
        }
        // 整行不超过窄屏，图标不会被挤出可视区
        assertTrue("$label: 操作行越出窄屏", row.right <= narrowWidth + 1.dp)
        assertTrue("$label: 时间越出可视区", bounds.left >= (-1).dp && bounds.right <= narrowWidth + 1.dp)

        // 外侧端贴边：助手/用户在同一行里的方向是镜像的
        // 外侧端贴边：助手（Start 对齐）时间在图标之前；用户（End 对齐）时间在图标之后；RTL 整体镜像。
        // 期望值从规格推导，而不是写死某个角色，免得两边对称性被只验一侧。
        val trails = ChatMessageVisualHierarchy.specFor(role).metaTrailsActions
        val timeAfterIcons = if (layoutDirection == LayoutDirection.Ltr) trails else !trails
        val firstIcon = icons.first()
        val iconCenterX = (firstIcon.left + firstIcon.right) / 2
        val timeCenterX = (bounds.left + bounds.right) / 2
        if (timeAfterIcons) {
            assertTrue("$label: 时间应贴在图标外端之后", (timeCenterX - iconCenterX).value > 0f)
        } else {
            assertTrue("$label: 时间应贴在图标外端之前", (timeCenterX - iconCenterX).value < 0f)
        }
    }

    // 边界值用 java.time 算再转 kotlinx 类型（kotlinx-datetime 0.8 的日期运算 API 变了，别在测试里赌）
    private val baseDay: LocalDate = LocalDate.now()

    /** 今天 14:56（只显示时刻那一档） */
    private val today = baseDay.atTime(14, 56, 7).toKotlinLocalDateTime()

    /** 昨天 23:59:07（「昨天 23:59」那一档） */
    private val yesterday = baseDay.minusDays(1).atTime(23, 59, 7).toKotlinLocalDateTime()

    /** 去年同一天 14:56:07（必须降级、不能折行的那一档） */
    private val previousYear = baseDay.minusYears(1).atTime(14, 56, 7).toKotlinLocalDateTime()

    @Test
    fun todayMessageStaysOnOneLine() {
        show(assistantAt(today))
        assertSingleLineRow("今天", MessageRole.ASSISTANT, LayoutDirection.Ltr, 1f)
    }

    @Test
    fun yesterdayMessageStaysOnOneLine() {
        show(assistantAt(yesterday))
        assertSingleLineRow("昨天", MessageRole.ASSISTANT, LayoutDirection.Ltr, 1f)
    }

    @Test
    fun crossYearMessageFallsBackInsteadOfWrapping() {
        show(assistantAt(previousYear))
        assertSingleLineRow("跨年", MessageRole.ASSISTANT, LayoutDirection.Ltr, 1f)
    }

    @Test
    fun crossYearMessageHoldsAt200PercentFontScale() {
        show(assistantAt(previousYear), fontScale = 2f)
        assertSingleLineRow("跨年 200%", MessageRole.ASSISTANT, LayoutDirection.Ltr, 2f)
    }

    @Test
    fun crossYearMessageHoldsInRtl() {
        show(assistantAt(previousYear), layoutDirection = LayoutDirection.Rtl)
        assertSingleLineRow("跨年 RTL", MessageRole.ASSISTANT, LayoutDirection.Rtl, 1f)
    }

    @Test
    fun userMessageTimestampHoldsAt200PercentFontScale() {
        show(userAt(yesterday), fontScale = 2f)
        assertSingleLineRow("用户 200%", MessageRole.USER, LayoutDirection.Ltr, 2f)
    }

    @Test
    fun userMessageTimestampHoldsInRtl() {
        show(userAt(yesterday), layoutDirection = LayoutDirection.Rtl)
        assertSingleLineRow("用户 RTL", MessageRole.USER, LayoutDirection.Rtl, 1f)
    }
}
