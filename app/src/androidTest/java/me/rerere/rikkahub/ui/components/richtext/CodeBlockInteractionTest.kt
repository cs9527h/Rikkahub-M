package me.rerere.rikkahub.ui.components.richtext

import android.content.Context
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.Navigator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CodeBlockInteractionTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var copied: String? = null

    private fun show(code: String, autoCollapse: Boolean, autoWrap: Boolean): StateRestorationTester {
        return StateRestorationTester(compose).also { restoration ->
            restoration.setContent {
                val platformClipboard = LocalClipboard.current
                val clipboard = remember(platformClipboard) {
                    object : Clipboard by platformClipboard {
                        override suspend fun setClipEntry(clipEntry: ClipEntry?) {
                            copied = clipEntry?.clipData?.getItemAt(0)?.text?.toString()
                        }
                    }
                }
                val settings = remember {
                    Settings(
                        displaySetting = DisplaySetting(
                            codeBlockAutoCollapse = autoCollapse,
                            codeBlockAutoWrap = autoWrap,
                            showLineNumbers = false,
                        )
                    )
                }
                val navigator = remember { Navigator(mutableListOf()) }
                MaterialExpressiveTheme {
                    CompositionLocalProvider(
                        LocalSettings provides settings,
                        LocalNavController provides navigator,
                        LocalClipboard provides clipboard,
                    ) {
                        HighlightCodeBlock(code, "kotlin", modifier = Modifier.width(260.dp))
                    }
                }
            }
        }
    }

    @Test
    fun copyFromCollapsedBlockIncludesHiddenLinesAndPreservesSource() {
        val code = (1..15).joinToString("\r\n") { "  val item$it = $it  " } + "\r\n"
        show(code, autoCollapse = true, autoWrap = true)
        compose.onNodeWithText(context.getString(R.string.code_block_expand)).assertIsDisplayed()
        compose.onNodeWithContentDescription(context.getString(R.string.code_block_copy)).performClick()
        compose.runOnIdle { assertEquals(code, copied) }
    }

    @Test
    fun longBlockCanBeCollapsedManuallyWithAutoCollapseDisabledAndRestoresChoice() {
        val restoration = show((1..14).joinToString("\n") { "line $it" }, autoCollapse = false, autoWrap = true)
        val collapse = context.getString(R.string.code_block_collapse)
        val expand = context.getString(R.string.code_block_expand)
        compose.onNodeWithText(collapse).performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(expand).assertIsDisplayed().performClick()
        compose.onNodeWithText(collapse).assertIsDisplayed()
    }

    @Test
    fun unwrappedLongLineScrollsHorizontally() {
        show("val sample = \"" + "long code ".repeat(36) + "\"", autoCollapse = false, autoWrap = false)
        val horizontal = SemanticsProperties.HorizontalScrollAxisRange
        val scrollNode = compose.onNode(SemanticsMatcher.keyIsDefined(horizontal), useUnmergedTree = true)
        scrollNode.assertIsDisplayed().performTouchInput { swipeLeft() }
        val range = scrollNode.fetchSemanticsNode().config[horizontal]
        compose.runOnIdle {
            assertTrue("long line must overflow", range.maxValue() > 0f)
            assertTrue("swipe must change scroll position", range.value() > 0f)
        }
    }
}
