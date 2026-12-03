package me.rerere.rikkahub.ui.a11y

import android.content.Context
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ai.ModelListState
import me.rerere.rikkahub.ui.components.ai.ModelSelectorButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import me.rerere.rikkahub.ui.pages.setting.BuiltInToolsSettings
import me.rerere.rikkahub.ui.pages.setting.components.textFieldItem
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

    @Test
    fun eachCredentialHasAnIndependentLabeledVisibilityActionAtTwoHundredPercent() {
        val apiKey = context.getString(R.string.setting_provider_page_api_key)
        val privateKey = context.getString(R.string.setting_provider_page_private_key)
        val showApiKey = context.getString(R.string.setting_provider_page_show_credential, apiKey)
        val hideApiKey = context.getString(R.string.setting_provider_page_hide_credential, apiKey)
        val showPrivateKey = context.getString(R.string.setting_provider_page_show_credential, privateKey)
        val hidePrivateKey = context.getString(R.string.setting_provider_page_hide_credential, privateKey)
        var credentialEdits = 0

        compose.setContent {
            val normal = LocalDensity.current
            MaterialExpressiveTheme {
                CompositionLocalProvider(LocalDensity provides Density(normal.density, fontScale = 2f)) {
                    CardGroup {
                        textFieldItem(
                            label = R.string.setting_provider_page_api_key,
                            value = "synthetic-api-value",
                            secret = true,
                            maxLines = 3,
                            onValueChange = { credentialEdits++ },
                        )
                        textFieldItem(
                            label = R.string.setting_provider_page_private_key,
                            value = "synthetic-private-value",
                            secret = true,
                            minLines = 3,
                            maxLines = 6,
                            onValueChange = { credentialEdits++ },
                        )
                    }
                }
            }
        }

        compose.onNodeWithContentDescription(showApiKey).assertIsDisplayed().assertHasClickAction().performClick()
        compose.onNodeWithContentDescription(hideApiKey).assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithContentDescription(showApiKey).assertDoesNotExist()
        compose.onNodeWithContentDescription(showPrivateKey).assertIsDisplayed().assertHasClickAction().performClick()
        compose.onNodeWithContentDescription(hidePrivateKey).assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithContentDescription(hideApiKey).performClick()
        compose.onNodeWithContentDescription(showApiKey).assertIsDisplayed()
        compose.onNodeWithContentDescription(hidePrivateKey).assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, credentialEdits) }
    }

    @Test
    fun builtInToolRowsExposeOneLabeledSwitchEach() {
        val selected = mutableStateOf<Set<BuiltInTools>>(setOf(BuiltInTools.UrlContext))
        var writes = 0
        compose.setContent {
            MaterialExpressiveTheme {
                BuiltInToolsSettings(tools = selected.value, onUpdateTools = {
                    selected.value = it
                    writes++
                })
            }
        }

        // The decorative trailing glyph must not be a second focus/action target.
        compose.onAllNodes(hasClickAction(), useUnmergedTree = true).assertCountEquals(3)
        val switchRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)
        val search = compose.onNode(hasText(context.getString(R.string.setting_page_built_in_tools_search)) and switchRole)
        val urlContext = compose.onNode(
            hasText(context.getString(R.string.setting_page_built_in_tools_url_context)) and switchRole
        )
        search.assertIsDisplayed().assertIsOff().performClick()
        search.assertIsOn()
        urlContext.assertIsOn()
        compose.runOnIdle {
            assertEquals(1, writes)
            assertEquals(setOf(BuiltInTools.Search, BuiltInTools.UrlContext), selected.value)
        }
        search.performClick()
        search.assertIsOff()
        urlContext.assertIsOn()
        compose.runOnIdle { assertEquals(2, writes) }
    }

    @Test
    fun webPasswordVisibilityButtonAnnouncesItsNextAction() {
        val subject = context.getString(R.string.setting_page_web_server_password)
        val show = context.getString(R.string.setting_provider_page_show_credential, subject)
        val hide = context.getString(R.string.setting_provider_page_hide_credential, subject)
        val visible = mutableStateOf(false)
        var toggles = 0

        compose.setContent {
            val density = LocalDensity.current
            MaterialExpressiveTheme {
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    CredentialVisibilityButton(
                        credentialLabel = R.string.setting_page_web_server_password,
                        visible = visible.value,
                        onClick = {
                        visible.value = !visible.value
                        toggles++
                        },
                    )
                }
            }
        }

        val buttonRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
        compose.onAllNodes(hasClickAction(), useUnmergedTree = true).assertCountEquals(1)
        compose.onNodeWithContentDescription(show).assertIsDisplayed().assert(buttonRole)
            .assertHasClickAction().performClick()
        compose.onNodeWithContentDescription(show).assertDoesNotExist()
        compose.onNodeWithContentDescription(hide).assertIsDisplayed().assert(buttonRole)
            .assertHasClickAction().performClick()
        compose.onNodeWithContentDescription(hide).assertDoesNotExist()
        compose.onNodeWithContentDescription(show).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(2, toggles)
            assertEquals(false, visible.value)
        }
    }

    @Test
    fun proxyPasswordVisibilityExposesFocusAndClickToAndroidAccessibility() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val subject = context.getString(R.string.backup_page_password)
        val show = context.getString(R.string.setting_provider_page_show_credential, subject)
        val hide = context.getString(R.string.setting_provider_page_hide_credential, subject)
        val visible = mutableStateOf(false)

        compose.setContent {
            val density = LocalDensity.current
            MaterialExpressiveTheme {
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    CredentialVisibilityButton(
                        credentialLabel = R.string.backup_page_password,
                        visible = visible.value,
                        onClick = { visible.value = !visible.value },
                    )
                }
            }
        }

        fun find(label: String) = automation.rootInActiveWindow?.findByDescription(label).orEmpty()

        compose.waitUntil(5_000) { find(show).isNotEmpty() }
        val button = find(show).single()
        assertEquals("android.widget.Button", button.className.toString())
        assertTrue(button.isVisibleToUser)
        assertTrue(button.isClickable)
        assertTrue(button.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS))
        compose.waitUntil(5_000) { find(show).singleOrNull()?.isAccessibilityFocused == true }
        assertTrue(find(show).single().performAction(AccessibilityNodeInfo.ACTION_CLICK))

        compose.waitUntil(5_000) { find(hide).isNotEmpty() }
        assertTrue(find(show).isEmpty())
        assertEquals("android.widget.Button", find(hide).single().className.toString())
        assertTrue(find(hide).single().performAction(AccessibilityNodeInfo.ACTION_CLICK))

        compose.waitUntil(5_000) { find(show).isNotEmpty() }
        assertTrue(find(hide).isEmpty())
        compose.runOnIdle { assertEquals(false, visible.value) }
    }

    private fun AccessibilityNodeInfo.findByDescription(label: String): List<AccessibilityNodeInfo> = buildList {
        if (contentDescription?.toString() == label) add(this@findByDescription)
        for (index in 0 until childCount) {
            val child = getChild(index) ?: continue
            addAll(child.findByDescription(label))
        }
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
