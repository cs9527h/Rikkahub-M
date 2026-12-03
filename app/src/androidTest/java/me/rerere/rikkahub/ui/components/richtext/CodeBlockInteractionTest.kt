package me.rerere.rikkahub.ui.components.richtext

import android.content.Context
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.test.onAllNodesWithText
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
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.ui.toast.Toaster
import me.rerere.ui.toast.rememberToasterState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CodeBlockInteractionTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var copied: String? = null

    private fun show(
        code: String,
        language: String = "kotlin",
        autoCollapse: Boolean,
        autoWrap: Boolean,
    ): StateRestorationTester {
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
                val toaster = rememberToasterState()
                MaterialExpressiveTheme {
                    CompositionLocalProvider(
                        LocalSettings provides settings,
                        LocalNavController provides navigator,
                        LocalClipboard provides clipboard,
                        LocalToaster provides toaster,
                    ) {
                        Box {
                            HighlightCodeBlock(code, language, modifier = Modifier.width(260.dp))
                            Toaster(toaster)
                        }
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
    fun copyReportsThroughToaster() {
        val code = (1..15).joinToString("\n") { "line $it" }
        show(code, autoCollapse = true, autoWrap = true)
        compose.onNodeWithContentDescription(context.getString(R.string.code_block_copy)).performClick()
        val confirmation = context.getString(R.string.code_block_copied)
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText(confirmation).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(confirmation).assertIsDisplayed()
        compose.runOnIdle { assertEquals(code, copied) }
    }

    @Test
    fun collapsedBlockReportsHowManyLinesAreHidden() {
        show((1..14).joinToString("\n") { "line $it" }, autoCollapse = true, autoWrap = true)
        compose.onNodeWithText(context.getString(R.string.code_block_hidden_lines, 4)).assertIsDisplayed()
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
    fun unknownLanguageKeepsItsOwnLabelAndPlainTextFallsBackToLocalizedName() {
        show("stage 1\nstage 2", language = "brainfuck", autoCollapse = false, autoWrap = true)
        compose.onNodeWithText("brainfuck").assertIsDisplayed()
    }

    @Test
    fun missingLanguageUsesLocalizedPlainTextLabel() {
        show("no language here", language = "plaintext", autoCollapse = false, autoWrap = true)
        compose.onNodeWithText(context.getString(R.string.code_block_plain_text)).assertIsDisplayed()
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
