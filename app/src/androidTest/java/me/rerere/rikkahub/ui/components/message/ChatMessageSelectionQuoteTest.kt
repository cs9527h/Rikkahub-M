package me.rerere.rikkahub.ui.components.message

import android.content.Context
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ChatMessageSelectionQuoteTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun quoteUsesTheExactPartialRangeAcrossTwoDisplayedParts() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val quoteLabel = context.getString(R.string.chat_message_quote)
        var quoted: String? = null
        var dismissed = false
        val message = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("prefix first"), UIMessagePart.Text("second suffix")),
        )
        compose.setContent {
            MaterialExpressiveTheme {
                ChatMessageCopySheet(
                    message = message,
                    onQuoteSelection = { quoted = it },
                    onDismissRequest = { dismissed = true },
                )
            }
        }

        compose.onNodeWithText(quoteLabel).assertIsNotEnabled()
        compose.runOnIdle { assertNull(quoted) }
        val selected = "first\n\nsecond"
        val start = "prefix ".length
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetSelection))
            .performSemanticsAction(SemanticsActions.SetSelection) { select ->
                assertTrue(select(start, start + selected.length, false))
            }
        compose.onNodeWithText(quoteLabel).performClick()
        compose.runOnIdle {
            assertEquals(selected, quoted)
            assertTrue(dismissed)
        }
    }
}
