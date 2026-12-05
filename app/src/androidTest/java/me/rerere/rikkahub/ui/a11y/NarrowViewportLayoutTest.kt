package me.rerere.rikkahub.ui.a11y

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupValue
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import me.rerere.rikkahub.ui.pages.setting.components.textFieldItem
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * RM-011：320dp 窄屏 × 200% 字号下的布局回归（跑在 CI 的模拟器上，不需要真机手点）。
 *
 * 之前 200% 字号有成组的用例（[LargeFontAccessibilityTest]、[LargeFontPageCoverageTest]），
 * 但它们都在设备默认宽度上跑；**窄屏这一半是空着的**——320dp 恰好是「小屏手机 + 分出侧栏」
 * 时的内容宽度，行内标题 + 取值、长译文选项这类横向组合最容易在这里挤出容器。
 *
 * 断言口径是「越界」而不是像素快照：用 `getUnclippedBoundsInRoot()` 取未裁剪边界，
 * 只要节点右边界超过 320dp 就算失败——裁剪会让 `assertIsDisplayed()` 也照样通过，
 * 光靠可见性断言抓不到这类问题。
 *
 * 这组用例替代的是「窄屏逐页手点」的一部分，**不等于**真机观感验收：颜色、层次、
 * 折叠屏物理开合的观感仍然要人眼看，RM-011 不会因为这里变绿而勾选。
 */
@RunWith(AndroidJUnit4::class)
class NarrowViewportLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    /** 320dp：小屏手机的内容宽度，也是常见折叠屏外屏的可用宽度。 */
    private val narrow = 320

    private fun setNarrow(fontScale: Float, content: @Composable () -> Unit) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = fontScale),
            ) {
                MaterialExpressiveTheme {
                    Box(Modifier.width(narrow.dp)) { content() }
                }
            }
        }
        compose.waitForIdle()
    }

    /** 右边界不许越过 320dp；左边界不许跑到容器外。 */
    private fun assertFitsNarrow(what: String, bounds: DpRect) {
        assertTrue(
            "$what 在 320dp 窄屏下右边界越界：$bounds（容器宽 ${narrow}.dp）",
            bounds.right <= narrow.dp + 0.5.dp,
        )
        assertTrue(
            "$what 在 320dp 窄屏下左边界越界：$bounds",
            bounds.left >= (-0.5).dp,
        )
    }

    @Test
    fun credentialFieldFitsNarrowViewportAtTwoHundredPercent() {
        val label = R.string.setting_provider_page_api_key

        setNarrow(fontScale = 2f) {
            CardGroup {
                textFieldItem(
                    label = label,
                    value = "sk-narrow-viewport-0123456789abcdef0123456789",
                    secret = true,
                    onValueChange = {},
                )
            }
        }

        compose.onNodeWithText(context.getString(label)).assertIsDisplayed()

        val field = compose.onNode(hasSetTextAction()).assertIsDisplayed()
        assertFitsNarrow("凭据输入框", field.getUnclippedBoundsInRoot())
    }

    @Test
    fun longChoiceLabelsFitNarrowViewportAtTwoHundredPercent() {
        val labels = listOf(
            "自动选择最适合当前任务的模型",
            "总是使用我指定的模型",
            "不限制，由助手自己决定",
        )

        setNarrow(fontScale = 2f) {
            ConnectedChoiceButtons(
                options = labels,
                selected = labels.first(),
                onSelect = {},
                modifier = Modifier.fillMaxWidth(),
            ) { option, selected ->
                ConnectedChoiceLabel(text = option, selected = selected)
            }
        }

        labels.forEach { label ->
            val node = compose.onNodeWithText(label).assertIsDisplayed()
            assertFitsNarrow("选项「$label」", node.getUnclippedBoundsInRoot())
        }
    }

    @Test
    fun cardGroupValueFitsNarrowRowAtTwoHundredPercent() {
        setNarrow(fontScale = 2f) {
            Row(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Text(text = "上下文窗口上限（tokens）", modifier = Modifier.weight(1f))
                CardGroupValue(text = "1,234,567,890")
            }
        }

        val value = compose.onNodeWithText("1,234,567,890").assertIsDisplayed()
        assertFitsNarrow("取值标签", value.getUnclippedBoundsInRoot())
    }

    /**
     * 对照：同样三个位置在 100% 字号下必须也在容器内。
     *
     * 有了这一条，窄屏下失败时能一眼分清是「本来就挤」还是「字号放大后才挤」。
     */
    @Test
    fun sameLayoutFitsNarrowViewportAtDefaultFontScale() {
        val labels = listOf("自动选择最适合当前任务的模型", "总是使用我指定的模型")

        setNarrow(fontScale = 1f) {
            ConnectedChoiceButtons(
                options = labels,
                selected = labels.first(),
                onSelect = {},
                modifier = Modifier.fillMaxWidth(),
            ) { option, selected ->
                ConnectedChoiceLabel(text = option, selected = selected)
            }
        }

        labels.forEach { label ->
            val node = compose.onNodeWithText(label).assertIsDisplayed()
            assertFitsNarrow("选项「$label」（100%）", node.getUnclippedBoundsInRoot())
        }
    }
}
