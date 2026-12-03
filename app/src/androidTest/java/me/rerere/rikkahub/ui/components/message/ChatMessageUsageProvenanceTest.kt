package me.rerere.rikkahub.ui.components.message

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.context.LocalSettings
import org.junit.Rule
import org.junit.Test

class ChatMessageUsageProvenanceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun finishedAssistantShowsEstimatedOutputOnlyWhenProviderUsageIsAbsent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = Settings().let { it.copy(displaySetting = it.displaySetting.copy(showTokenUsage = true)) }
        // Four ASCII letters are one estimated token with the existing text heuristic.
        val pending = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("word")))
        val finished = pending.copy(finishedAt = pending.createdAt)
        val message = mutableStateOf(pending)
        val estimated = context.getString(R.string.chat_message_usage_estimated, "1")
        val unavailable = context.getString(R.string.chat_message_usage_not_reported)
        val actualZero = context.getString(R.string.chat_message_usage_context_short, "0")
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalSettings provides settings) {
                    ChatMessageNerdLine(message.value)
                }
            }
        }

        compose.onNodeWithText(estimated).assertDoesNotExist()
        compose.onNodeWithText(unavailable).assertDoesNotExist()
        compose.runOnIdle { message.value = finished }
        compose.onNodeWithText(estimated).assertIsDisplayed()
        compose.onNodeWithText(unavailable).assertDoesNotExist()

        compose.runOnIdle { message.value = finished.copy(lastUsage = TokenUsage()) }
        compose.onNodeWithText(actualZero).assertIsDisplayed()
        compose.onNodeWithText(estimated).assertDoesNotExist()
        compose.onNodeWithText(unavailable).assertDoesNotExist()

        compose.runOnIdle {
            // The usage component does not render or load the synthetic media.
            message.value = finished.copy(parts = listOf(UIMessagePart.Image("file:///unused.png")))
        }
        compose.onNodeWithText(unavailable).assertIsDisplayed()
        compose.onNodeWithText(estimated).assertDoesNotExist()
        compose.onNodeWithText(actualZero).assertDoesNotExist()
    }
}
