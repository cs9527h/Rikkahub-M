package me.rerere.rikkahub.ui.pages.translator

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TranslatorViewportTest {
    @get:Rule val compose = createComposeRule()

    @Test fun editorKeepsItsDraftWhenViewportWidensAndShortens() {
        val wide = mutableStateOf(false)
        var measured = IntSize.Zero
        var compactWidthPx = 0
        var capWidthPx = 0
        var wideCapHeightPx = 0
        compose.setContent {
            MaterialExpressiveTheme {
                with(LocalDensity.current) {
                    compactWidthPx = (320 * density).roundToInt()
                    capWidthPx = (720 * density).roundToInt()
                    wideCapHeightPx = (260 * density).roundToInt()
                }
                Box(
                    Modifier.requiredSize(
                        width = if (wide.value) 960.dp else 320.dp,
                        height = if (wide.value) 260.dp else 420.dp,
                    ),
                ) {
                    TranslatorViewport {
                        Box(Modifier.fillMaxSize().onSizeChanged { measured = it }) {
                            var draft by remember { mutableStateOf("") }
                            InputCard(text = draft, onTextChange = { draft = it }, onPaste = {})
                        }
                    }
                }
            }
        }
        val editor = compose.onNode(hasSetTextAction())
        editor.performTextReplacement("Synthetic retained translation")
        // 输入框获得焦点后软键盘会弹出，TranslatorViewport 的 imePadding() 会把键盘高度
        // 从可用高度里扣掉。这段用例把视口压到 260dp 高，键盘（约 378dp）比视口还高，
        // 于是内层 Box 被压成 0 高：release 全量门禁 run 47131520257 报的
        // "宽屏高度应收窄到 260dp，实际 0px（紧凑态 126px）" 就是这个原因，
        // 126px = 420dp - 键盘高度，并不是窗口收窄逻辑回归。
        // 这个用例要验的是视口收窄后草稿不丢、宽度上限仍生效，与 IME 无关，先把键盘收起来。
        compose.waitForIdle()
        Espresso.closeSoftKeyboard()
        compose.waitForIdle()
        // IME 收起时 insets 有动画，waitForIdle 不保证动画已结束；等高度恢复成正数再测。
        compose.waitUntil(timeoutMillis = 5_000) { measured.height > 0 }
        var originalHeight = 0
        compose.runOnIdle {
            assertEquals(compactWidthPx, measured.width)
            originalHeight = measured.height
            wide.value = true
        }
        // 改完尺寸状态必须等下一帧布局，不能在同一个 runOnIdle 里读旧尺寸：
        // 之前的断言在 recomposition 前执行，宽高都还是紧凑态的值。
        compose.waitForIdle()
        editor.assertTextContains("Synthetic retained translation")
        compose.runOnIdle {
            assertEquals(capWidthPx, measured.width)
            val expectedWideHeight = wideCapHeightPx
            assertEquals(
                "宽屏高度应是 260dp（紧凑态 ${originalHeight}px，键盘已收起）",
                expectedWideHeight,
                measured.height,
            )
            assertTrue(
                "宽屏高度必须比紧凑态更矮，实际 ${measured.height}px（紧凑态 ${originalHeight}px）",
                measured.height < originalHeight,
            )
            wide.value = false
        }
        compose.waitForIdle()
        editor.assertTextContains("Synthetic retained translation")
        compose.runOnIdle { assertEquals(compactWidthPx, measured.width) }
    }
}
