package me.rerere.rikkahub.ui.a11y

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ai.ModelListState
import me.rerere.rikkahub.ui.components.ai.ModelSelectorButton
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

/**
 * RM-021：触控区域 ≥48dp、200% 字号下选项组不挤压标签、图标按钮有语义标签。
 *
 * 这里用 [LocalDensity] 覆盖 fontScale 来模拟系统字体 200%，和 ChatSelectionAccessibilityTest 同一套写法。
 */
@RunWith(AndroidJUnit4::class)
class LargeFontAccessibilityTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val labels = listOf("Follow system", "Light", "Dark")

    @Test
    fun minimumTouchTargetExpandsACompactVisualWithoutGrowingIt() {
        compose.setContent {
            MaterialExpressiveTheme {
                Column {
                    Box(
                        Modifier
                            .minimumTouchTarget()
                            .background(Color.Transparent)
                            .testTag("hit-target")
                    ) { Box(Modifier.size(AccessibilityPolicy.COMPACT_ICON_BUTTON_VISUAL_DP.dp)) }
                    Box(Modifier.size(AccessibilityPolicy.COMPACT_ICON_BUTTON_VISUAL_DP.dp).testTag("visual"))
                }
            }
        }

        val hit = compose.onNodeWithTag("hit-target").getUnclippedBoundsInRoot()
        val visual = compose.onNodeWithTag("visual").getUnclippedBoundsInRoot()

        assertTrue(
            "命中区域宽度应 ≥48dp，实际 ${hit.right - hit.left}",
            (hit.right - hit.left) >= AccessibilityPolicy.MIN_TOUCH_TARGET_DP.dp,
        )
        assertTrue(
            "命中区域高度应 ≥48dp，实际 ${hit.bottom - hit.top}",
            (hit.bottom - hit.top) >= AccessibilityPolicy.MIN_TOUCH_TARGET_DP.dp,
        )
        // 视觉尺寸保持 30dp：放大的是命中区域，不是图标本身
        assertEquals(30f, (visual.right - visual.left).value, 0.5f)
    }

    @Test
    fun choiceGroupStacksAtTwoHundredPercentFontScale() {
        showChoiceGroup(fontScale = 2f)

        val bounds = labels.associateWith { label ->
            compose.onNodeWithText(label).assertIsDisplayed().getUnclippedBoundsInRoot()
        }

        // 竖排：每个按钮占满整行，前后两个按钮垂直方向不重叠
        labels.zipWithNext().forEach { (first, second) ->
            val top = bounds.getValue(first)
            val bottom = bounds.getValue(second)
            assertTrue(
                "「$first」与「$second」在 200% 字号下应该换行而不是并排：$top / $bottom",
                bottom.top >= top.bottom - 1.dp,
            )
        }
        // 每个按钮都得满足最小触控高度
        bounds.forEach { (label, rect) ->
            assertTrue(
                "「$label」按钮高度应 ≥48dp，实际 ${rect.bottom - rect.top}",
                (rect.bottom - rect.top) >= AccessibilityPolicy.MIN_TOUCH_TARGET_DP.dp,
            )
        }
    }

    @Test
    fun choiceGroupStaysOnOneRowAtDefaultFontScale() {
        showChoiceGroup(fontScale = 1f)

        val centers = labels.map { label ->
            val rect = compose.onNodeWithText(label).assertIsDisplayed().getUnclippedBoundsInRoot()
            (rect.top + rect.bottom) / 2f
        }

        // 默认字号下三个按钮仍然在同一行：中心线一致
        centers.forEach { center ->
            assertEquals(centers.first().value, center.value, 1f)
        }
    }

    @Test
    fun fontScaleOverrideActuallyScalesText() {
        // 断言测试本身确实放大到了 200%：否则上面的换行断言可能是假阳性
        val scale = mutableFloatStateOf(1f)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = scale.floatValue),
            ) {
                MaterialExpressiveTheme {
                    Text("Large font probe", Modifier.testTag("probe"))
                }
            }
        }

        fun probeHeight() = compose.onNodeWithTag("probe").assertIsDisplayed()
            .getUnclippedBoundsInRoot()
            .let { it.bottom - it.top }

        val baseHeight = probeHeight()
        compose.runOnIdle { scale.floatValue = 2f }
        compose.waitForIdle()
        val scaledHeight = probeHeight()

        assertTrue(
            "200% 字号下文字高度应大于 100%：$baseHeight → $scaledHeight",
            scaledHeight > baseHeight,
        )
    }

    @Test
    fun iconOnlyModelSelectorAnnouncesTheCurrentModel() {
        val modelId = Uuid.random()
        val providers = listOf(
            ProviderSetting.OpenAI(
                models = listOf(
                    Model(modelId = "test-model", displayName = "Test Model", id = modelId),
                ),
            )
        )
        val state = ModelListState(modelId = modelId, providers = providers, type = ModelType.CHAT)

        compose.setContent {
            MaterialExpressiveTheme {
                Box(Modifier.fillMaxWidth()) {
                    ModelSelectorButton(state = state, onlyIcon = true)
                }
            }
        }

        val expected = context.getString(R.string.model_selector_open_action_current, "Test Model")
        val node = compose.onNodeWithContentDescription(expected).assertIsDisplayed()
        val bounds = node.getUnclippedBoundsInRoot()
        assertTrue(
            "模型选择器命中区域应 ≥48dp，实际 ${bounds.right - bounds.left} x ${bounds.bottom - bounds.top}",
            (bounds.right - bounds.left) >= AccessibilityPolicy.MIN_TOUCH_TARGET_DP.dp &&
                (bounds.bottom - bounds.top) >= AccessibilityPolicy.MIN_TOUCH_TARGET_DP.dp,
        )
    }

    private fun showChoiceGroup(fontScale: Float) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = fontScale),
            ) {
                MaterialExpressiveTheme {
                    ConnectedChoiceButtons(
                        options = labels,
                        selected = labels.first(),
                        onSelect = {},
                        modifier = Modifier.fillMaxWidth(),
                    ) { option, selected ->
                        ConnectedChoiceLabel(text = option, selected = selected)
                    }
                }
            }
        }
        compose.waitForIdle()
    }
}
