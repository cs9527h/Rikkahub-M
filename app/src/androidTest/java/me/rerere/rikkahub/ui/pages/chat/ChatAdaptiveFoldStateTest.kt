package me.rerere.rikkahub.ui.pages.chat

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.flow.MutableStateFlow
import me.rerere.asr.ASRState
import me.rerere.rikkahub.RouteActivity
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.ui.a11y.AccessibilityPolicy
import me.rerere.rikkahub.ui.components.ai.ChatInput
import me.rerere.rikkahub.ui.context.LocalASRState
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.hooks.ChatInputState
import me.rerere.rikkahub.ui.hooks.CustomAsrState
import me.rerere.ui.toast.rememberToasterState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * RM-020：折叠屏展开 / 合拢、旋转时布局连续且状态保留。
 *
 * 覆盖两件在真机上会分别翻车的事：
 * 1. [RouteActivity] 是否真的「自己处理」折叠与旋转——`configChanges` 少了
 *    `screenLayout|smallestScreenSize` 时，折叠屏展开会重建 Activity，外壳之上的
 *    `remember { ChatPageUiState() }`、`rememberLazyListState()` 等界面状态全丢，
 *    「展开保持状态」只在 Compose 预览里成立；
 * 2. 单栏 ↔ 双栏切换时，提到外壳之上的状态（和 `ChatPage` 里的 `remember` 同一位置）
 *    是否仍是同一份对象、输入草稿是否原样留在输入框里、正文是否随形态连续改宽。
 *
 * 注意：这是自动化布局与状态断言，不等同于真机折叠屏（或 TalkBack）人工验收。
 */
@RunWith(AndroidJUnit4::class)
class ChatAdaptiveFoldStateTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun routeActivityHandlesFoldAndRotationWithoutRecreatingItself() {
        @Suppress("DEPRECATION")
        val info: ActivityInfo = context.packageManager.getActivityInfo(
            ComponentName(context, RouteActivity::class.java),
            PackageManager.GET_META_DATA,
        )
        val required = ActivityInfo.CONFIG_ORIENTATION or
            ActivityInfo.CONFIG_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or
            ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE

        assertEquals(
            "RouteActivity 必须自己处理旋转与折叠（orientation|screenSize|screenLayout|smallestScreenSize），" +
                "否则折叠屏展开会重建 Activity，remember 持有的界面状态会丢；" +
                "实际 configChanges=0x${Integer.toHexString(info.configChanges)}",
            required,
            info.configChanges and required,
        )
        // 旋转 / 展开时软键盘仍然只压住聊天正文，不能盖住输入框（RM-004 契约）。
        assertEquals(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
            info.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST,
        )
    }

    @Test
    fun expandingToTwoPanesKeepsComposerDraftAndTheStateHeldAboveTheShell() {
        val twoPane = mutableStateOf(false)
        val typed = "Synthetic draft typed before unfolding"
        val settings = Settings.dummy()
        val idleAsr = object : CustomAsrState {
            override val state = MutableStateFlow(ASRState())
            override fun start(onTranscriptChange: (String) -> Unit) = error("No microphone in this fixture")
            override fun stop() = Unit
            override fun cleanup() = Unit
        }
        // 每次重组都把当前界面状态记下来：跨形态之后应该只有同一个实例。
        val seenUiStates = mutableListOf<ChatPageUiState>()

        compose.setContent {
            MaterialExpressiveTheme {
                // 折叠屏展开态是 ≥600dp 的宽窗口（ChatAdaptivePolicy.TWO_PANE_MIN_WIDTH_DP）。
                // 测试设备只有手机宽度，直接把 twoPane 打开会把聊天区压到几十 dp：常驻抽屉
                // 吃掉大半宽度，输入行里的发送按钮被挤成 28dp 宽（CI 47281300256 /
                // job 144867284962：DpRect(width=28dp, height=48dp)）。
                // 这里不是硬塞一个超宽 Box（那样内容会越出窗口，assertIsDisplayed 直接判没显示），
                // 而是把 1dp 的像素改小，让**逻辑窗口宽度**达到展开态的 720dp：布局、断点、
                // 抽屉宽度与 48dp 命中区域全部仍按 dp 计算，走的还是 ChatAdaptiveScaffold /
                // ChatInput 的真实代码，断言一条没放松。
                val base = LocalDensity.current
                val expandedWidthDp = 720f
                val scale = (LocalConfiguration.current.screenWidthDp / expandedWidthDp).coerceAtMost(1f)
                CompositionLocalProvider(
                    LocalDensity provides Density(base.density * scale, base.fontScale),
                    LocalASRState provides idleAsr,
                    LocalSettings provides settings,
                    LocalToaster provides rememberToasterState(),
                ) {
                    val input = remember { ChatInputState() }
                    // 和 ChatPage 一样：界面状态提到自适应外壳之上，外壳换形态时不重建。
                    val uiState = remember { ChatPageUiState() }
                    seenUiStates += uiState
                    val drawerState = rememberDrawerState(DrawerValue.Closed)
                    ChatAdaptiveScaffold(
                        twoPane = twoPane.value,
                        drawerState = drawerState,
                        drawerContent = { Text(LIST_TEXT) },
                    ) { two ->
                        Scaffold(
                            modifier = Modifier.fillMaxSize(),
                            bottomBar = {
                                ChatInput(
                                    state = input,
                                    loading = false,
                                    settings = settings,
                                    assistant = settings.getCurrentAssistant(),
                                    chatModel = null,
                                    hazeState = rememberHazeState(),
                                    onUpdateChatModel = {},
                                    onUpdateAssistant = {},
                                    onMoreClick = {},
                                    onCancelClick = {},
                                    onSendClick = {},
                                    onLongSendClick = {},
                                )
                            },
                        ) { contentPadding ->
                            Column(Modifier.padding(contentPadding)) {
                                Text(if (two) TWO_PANE_TEXT else ONE_PANE_TEXT)
                            }
                        }
                    }
                }
            }
        }

        // 单栏：正文从窗口左边缘起。
        compose.onNodeWithText(ONE_PANE_TEXT).assertIsDisplayed()
        assertTrue("单栏正文应从左边缘起，实际 ${leftOf(ONE_PANE_TEXT)}", leftOf(ONE_PANE_TEXT) <= 8.dp)
        compose.onNodeWithTag("chat_input").performTextReplacement(typed)
        assertInput(typed)
        assertSendTarget()

        // 模拟折叠屏展开 / 旋转跨过 600dp：外壳换成常驻抽屉，两个槽位同时可见。
        compose.runOnIdle { twoPane.value = true }
        compose.waitForIdle()
        compose.onNodeWithText(TWO_PANE_TEXT).assertIsDisplayed()
        compose.onNodeWithText(LIST_TEXT).assertIsDisplayed()
        // 正文整体右移：聊天内容排在列表栏右侧，不是被抽屉盖住。
        assertTrue(
            "双栏时正文应排在列表栏右侧，实际左边距 ${leftOf(TWO_PANE_TEXT)}",
            leftOf(TWO_PANE_TEXT) > leftOf(LIST_TEXT),
        )
        // 草稿没被重建的输入框清掉，命中区域也没变。
        assertInput(typed)
        assertSendTarget()
        compose.runOnIdle {
            assertEquals("外壳之上的界面状态被重建了：$seenUiStates", 1, seenUiStates.distinct().size)
        }

        // 合拢回去：仍是同一份状态，草稿还在，正文回到左边缘。
        compose.runOnIdle { twoPane.value = false }
        compose.waitForIdle()
        compose.onNodeWithText(ONE_PANE_TEXT).assertIsDisplayed()
        assertInput(typed)
        assertSendTarget()
        compose.runOnIdle { assertEquals(1, seenUiStates.distinct().size) }
        // 读节点边界同样要在主线程之外（runOnIdle 里调 Compose 测试 API 会直接抛
        // IllegalStateException: ... cannot be run from the main thread）。
        assertTrue("合拢回单栏后正文应回到左边缘，实际 ${leftOf(ONE_PANE_TEXT)}", leftOf(ONE_PANE_TEXT) <= 8.dp)
    }

    private fun leftOf(text: String) = compose.onNodeWithText(text).getUnclippedBoundsInRoot().left

    private fun assertInput(text: String) {
        compose.onNodeWithTag("chat_input").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(text)),
        )
    }

    private fun assertSendTarget() {
        val bounds = compose.onNodeWithTag("chat_send_button").assertIsDisplayed().getUnclippedBoundsInRoot()
        // 允许 1dp 的像素换算误差。
        assertTrue(
            "发送按钮命中区域应 ≥${AccessibilityPolicy.MIN_TOUCH_TARGET_DP}dp，实际 $bounds",
            bounds.right - bounds.left >= (AccessibilityPolicy.MIN_TOUCH_TARGET_DP - 1f).dp &&
                bounds.bottom - bounds.top >= (AccessibilityPolicy.MIN_TOUCH_TARGET_DP - 1f).dp,
        )
    }

    private companion object {
        const val ONE_PANE_TEXT = "One pane content"
        const val TWO_PANE_TEXT = "Two pane content"
        const val LIST_TEXT = "Synthetic conversation list"
    }
}
