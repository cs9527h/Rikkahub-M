package me.rerere.rikkahub.ui.pages.chat

import android.content.Context
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.rerere.rikkahub.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class ChatSelectionAccessibilityTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val ids = List(2) { Uuid.random() }
    private val state = ChatSelectionState().apply { start(ids.take(1)) }
    private var confirmations = 0

    private fun show() {
        compose.setContent {
            val scaledDensity = Density(LocalDensity.current.density, fontScale = 2f)
            CompositionLocalProvider(LocalDensity provides scaledDensity) {
                MaterialExpressiveTheme {
                    ChatSelectionToolbar(
                        state = state,
                        allIds = ids,
                        onConfirm = { confirmations++ },
                    )
                }
            }
        }
    }

    @Test
    fun namedCancelActionClearsSelectionAtTwoHundredPercentFontScale() {
        show()

        compose.onNodeWithContentDescription(context.getString(R.string.chat_page_cancel_message_selection))
            .assertIsDisplayed()
            .performClick()

        compose.runOnIdle {
            assertFalse(state.selecting)
            assertTrue(state.selectedItems.isEmpty())
            assertEquals(0, confirmations)
        }
    }

    @Test
    fun namedExportOptionsActionOpensChooserCallbackAtTwoHundredPercentFontScale() {
        show()

        compose.onNodeWithContentDescription(context.getString(R.string.chat_page_open_message_export_options))
            .assertIsDisplayed()
            .performClick()

        compose.runOnIdle {
            assertEquals(1, confirmations)
            assertEquals(ids.take(1), state.selectedItems.toList())
        }
    }
}
