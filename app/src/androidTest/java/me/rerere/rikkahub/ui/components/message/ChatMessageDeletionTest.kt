package me.rerere.rikkahub.ui.components.message

import android.content.Context
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.ui.toast.rememberToasterState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.uuid.Uuid

class ChatMessageDeletionTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val deleted = mutableListOf<Uuid>()
    private val selected = mutableIntStateOf(0)
    private val first = notice("First notice")
    private val second = notice("Second notice")

    private fun notice(title: String): UIMessage =
        UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Notice(title, "synthetic body")))

    private fun label(id: Int) = context.getString(id)

    private fun show(vararg messages: UIMessage) {
        compose.setContent {
            val node = remember { MessageNode(messages = messages.toList()) }
            val settings = remember { Settings() }
            MaterialExpressiveTheme {
                CompositionLocalProvider(
                    LocalSettings provides settings,
                    LocalToaster provides rememberToasterState(),
                ) {
                    ChatMessage(
                        node = node.copy(selectIndex = selected.intValue),
                        onFork = {},
                        onRegenerate = {},
                        onEdit = {},
                        onShare = {},
                        onDelete = { deleted += it.id },
                        onUpdate = {},
                    )
                }
            }
        }
    }

    private fun requestNoticeDelete(noticeTitle: String) {
        compose.onNodeWithText(noticeTitle).performClick()
        compose.onNodeWithText(label(R.string.delete)).performClick()
        compose.onNodeWithText(label(R.string.chat_page_delete_message_confirm)).assertIsDisplayed()
    }

    @Test
    fun noticeDeleteRequiresConfirmationAndCancelLeavesItIntact() {
        show(first)
        requestNoticeDelete("First notice")
        compose.runOnIdle { assertTrue(deleted.isEmpty()) }
        compose.onNodeWithText(label(R.string.cancel)).performClick()
        compose.runOnIdle { assertTrue(deleted.isEmpty()) }

        compose.onNodeWithText(label(R.string.delete)).performClick()
        compose.onNodeWithText(label(R.string.confirm)).performClick()
        compose.runOnIdle { assertEquals(listOf(first.id), deleted) }
    }

    @Test
    fun checkpointDeleteWarnsAboutModelContextAndRequiresConfirmation() {
        val checkpoint = UIMessage.user("Synthetic summary").copy(isContextCheckpoint = true)
        show(checkpoint)
        compose.onNodeWithText(label(R.string.chat_page_compress_checkpoint_title)).performClick()
        compose.onNodeWithText(label(R.string.delete)).performClick()
        compose.onNodeWithText(label(R.string.chat_page_delete_checkpoint_message)).assertIsDisplayed()
        compose.runOnIdle { assertTrue(deleted.isEmpty()) }

        compose.onNodeWithText(label(R.string.confirm)).performClick()
        compose.runOnIdle { assertEquals(listOf(checkpoint.id), deleted) }
    }

    @Test
    fun switchingCandidateClosesConfirmationAndDoesNotDeleteEitherCandidate() {
        show(first, second)
        requestNoticeDelete("First notice")
        compose.runOnIdle { selected.intValue = 1 }

        compose.onNodeWithText(label(R.string.confirm)).assertDoesNotExist()
        compose.onNodeWithText("Second notice").assertIsDisplayed()
        compose.runOnIdle { assertTrue(deleted.isEmpty()) }

        // Switching back must not resurrect the previous confirmation.
        compose.runOnIdle { selected.intValue = 0 }
        compose.onNodeWithText(label(R.string.confirm)).assertDoesNotExist()
        compose.runOnIdle { assertTrue(deleted.isEmpty()) }
    }
}
