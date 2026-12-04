package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.MutableWindowInsets
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.rerere.rikkahub.ui.hooks.rememberChatComposerInsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * RM-004：IME insets 统一后的 Compose 回归。
 *
 * 既有 `ChatComposerInsetsTest` 校验跟随者与输入框按同一 inset 位移并回到基线；本类补两点：
 * - 键盘弹出时输入框不被键盘遮挡（输入框底边始终在键盘之上）；
 * - 键盘反复弹出/收起，列表滚动偏移不累积漂移（窗口不会被 IME 动画反复重算拽走）。
 *
 * 这里用合成的 [MutableWindowInsets] 驱动，不依赖真实输入法；滚动跟随契约与生产一致。
 */
@RunWith(AndroidJUnit4::class)
@ChatWindowGate
@OptIn(ExperimentalLayoutApi::class)
class ChatComposerOcclusionTest {
    @get:Rule val compose = createComposeRule()

    // Compose 之外（getUnclippedBoundsInRoot 的 Dp 结果）没有隐式 Density receiver，
    // 必须在 setContent 里把当前 Density 取出来，换算像素时显式带上。
    private var density: Density? = null

    private val composerTag = "composer-edge"

    private fun showHarness(keyboard: MutableWindowInsets): androidx.compose.foundation.lazy.LazyListState {
        lateinit var list: androidx.compose.foundation.lazy.LazyListState
        compose.setContent {
            density = LocalDensity.current
            list = rememberLazyListState()
            val insets = rememberChatComposerInsets(keyboard, WindowInsets(bottom = 24))
            val anchor = ChatScrollAnchorState()
            anchor.ImeAutoScroller(list, insets)
            Box(Modifier.fillMaxSize()) {
                LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
                    items(100) { Box(Modifier.fillMaxWidth().height(120.dp)) }
                }
                Box(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(insets)) {
                    Box(Modifier.height(8.dp).fillMaxWidth().testTag(composerTag))
                }
            }
        }
        compose.waitForIdle()
        return list
    }

    private fun composerBottom(): Float = with(compose) {
        val bottom = onNodeWithTag(composerTag).getUnclippedBoundsInRoot().bottom
        with(requireNotNull(density) { "尚未完成首帧组合，无法换算 Dp→px" }) { bottom.toPx() }
    }

    @Test
    fun composerIsNotOccludedWhenKeyboardIsOpen() {
        val keyboard = MutableWindowInsets(WindowInsets(bottom = 0))
        val list = showHarness(keyboard)
        val keyboardPx = 320

        compose.runOnIdle { keyboard.insets = WindowInsets(bottom = keyboardPx) }
        compose.waitForIdle()

        val bottom = composerBottom()
        val rootHeight = list.layoutInfo.viewportSize.height
        // 输入框底边必须留在键盘顶部之上（键盘高 320px，顶部 = 根高度 - 320px）。
        assertTrue(
            "键盘弹出后输入框被遮挡：composerBottom=$bottom rootHeight=$rootHeight keyboard=${keyboardPx}px",
            bottom <= rootHeight - keyboardPx + 1f,
        )
    }

    @Test
    fun repeatedImeToggleDoesNotDriftListOffset() {
        val keyboard = MutableWindowInsets(WindowInsets(bottom = 0))
        val list = showHarness(keyboard)

        fun listOffset(): Int = list.firstVisibleItemIndex * 120 + list.firstVisibleItemScrollOffset
        val baselineOffset = compose.runOnIdle { listOffset() }
        val baselineBottom = composerBottom()

        repeat(3) {
            compose.runOnIdle { keyboard.insets = WindowInsets(bottom = 320) }
            compose.waitForIdle()
            compose.runOnIdle { keyboard.insets = WindowInsets(bottom = 0) }
            compose.waitForIdle()

            // 每次收起后列表偏移必须回到基线，不能被 IME 动画逐次拽走。
            assertEquals("第 $it 轮收起后列表偏移漂移", baselineOffset, listOffset())
            assertEquals("第 $it 轮收起后输入框底边未回基线", baselineBottom, composerBottom(), 1f)
        }
    }
}
