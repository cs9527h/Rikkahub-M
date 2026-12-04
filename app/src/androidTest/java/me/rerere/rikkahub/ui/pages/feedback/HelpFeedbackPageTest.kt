package me.rerere.rikkahub.ui.pages.feedback

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.a11y.AccessibilityPolicy
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.ui.toast.rememberToasterState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 「帮助与反馈」用户端的界面冒烟测试（#695）。
 *
 * 只断言不依赖网络与像素的东西：标题/副标题/两个页签存在、入口能点开表单、
 * 200% 字号下不崩且主操作命中区域仍 ≥48dp。
 * 真实提交链路（服务端 201、限流 429、凭证 403）不在这里假装：生产服务器还没部署反馈路由，
 * 那部分是服务端 pytest + 客户端 JVM 单测的事。
 */
@RunWith(AndroidJUnit4::class)
class HelpFeedbackPageTest {
    @get:Rule
    val compose = createComposeRule()

    private fun setPageContent(fontScale: Float = 1f) {
        compose.setContent {
            val density = LocalDensity.current
            val backStack = remember { mutableListOf<NavKey>(Screen.HelpFeedback) }
            val navigator = remember(backStack) { Navigator(backStack) }
            val toaster = rememberToasterState()
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = fontScale),
                LocalNavController provides navigator,
                LocalToaster provides toaster,
            ) {
                MaterialExpressiveTheme {
                    Box(Modifier.fillMaxWidth()) { HelpFeedbackPage() }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun pageShowsTitleSubtitleAndBothTabs() {
        setPageContent()

        compose.onNodeWithText("帮助与反馈").assertIsDisplayed()
        compose.onNodeWithText("常见问题、意见建议与问题反馈").assertIsDisplayed()
        compose.onNodeWithText("全部").assertIsDisplayed()
        compose.onNodeWithText("我的").assertIsDisplayed()
    }

    @Test
    fun submitEntryOpensTheForm() {
        setPageContent()

        compose.onNodeWithTag(FEEDBACK_SUBMIT_ENTRY_TAG).assertIsDisplayed().performClick()
        compose.waitForIdle()

        // 表单第一屏就是「提交前请知悉」：保留期与收集说明必须出现在提交按钮之前
        compose.onNodeWithTag(FEEDBACK_SUBMIT_ENTRY_TAG).assertDoesNotExist()
        compose.onNodeWithText("提交前请知悉").assertIsDisplayed()
    }

    @Test
    fun twoHundredPercentFontScaleKeepsPrimaryActionTouchable() {
        setPageContent(fontScale = 2f)

        val button = compose.onNodeWithTag(FEEDBACK_SUBMIT_ENTRY_TAG).assertIsDisplayed()
        val bounds = button.getUnclippedBoundsInRoot()
        val minTarget = (AccessibilityPolicy.MIN_TOUCH_TARGET_DP - 1f).dp
        assertTrue(
            "200% 字号下「提交反馈」的命中区域应 ≥48dp，实际 ${bounds.bottom - bounds.top}",
            (bounds.bottom - bounds.top) >= minTarget,
        )
    }
}
