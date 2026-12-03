package me.rerere.rikkahub.ui.pages.chat

import android.content.Context
import android.graphics.Rect
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.printToString
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import me.rerere.ai.ui.UIMessagePart
import me.rerere.asr.ASRState
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.chat.ChatDraftSession
import me.rerere.rikkahub.data.chat.SharedPreferencesChatDraftStore
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.ui.a11y.AccessibilityPolicy
import me.rerere.rikkahub.ui.components.ai.ChatInput
import me.rerere.rikkahub.ui.context.LocalASRState
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.hooks.ChatComposerDraft
import me.rerere.rikkahub.ui.hooks.ChatInputState
import me.rerere.rikkahub.ui.hooks.CustomAsrState
import me.rerere.ui.toast.rememberToasterState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class ChatDraftSwitchWhileGeneratingTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val store = SharedPreferencesChatDraftStore(context)
    private val conversationA = Uuid.random().toString()
    private val conversationB = Uuid.random().toString()
    private val sentMessage = Uuid.random()

    @After
    fun clearSyntheticDrafts() {
        // Unmount first so the production owner flush cannot recreate the test keys.
        compose.runOnIdle { visible.value = null }
        compose.waitForIdle()
        store.clear(conversationA)
        store.clear(conversationB)
    }

    private val visible = mutableStateOf<String?>(conversationA)

    @Test
    fun switchingWhileGeneratingKeepsBothDraftsAndSeparatesSentMessageEdits() {
        val nextForA = "Next message for synthetic conversation A"
        val nextForB = "Different draft for synthetic conversation B"
        val sentText = "Earlier sent message"
        val editedText = "Updated earlier sent message"
        // Keep generation independent from the current composer owner, as ChatService does.
        // No real provider, network, or conversation database is needed by the draft path.
        val generation = SupervisorJob()
        val partialResponse = mutableStateOf("A reply chunk 1")
        val settings = Settings.dummy()
        val idleAsr = object : CustomAsrState {
            override val state = MutableStateFlow(ASRState())
            override fun start(onTranscriptChange: (String) -> Unit) = error("No microphone in this fixture")
            override fun stop() = Unit
            override fun cleanup() = Unit
        }
        var capturedEdit: Pair<Uuid, List<UIMessagePart>>? = null

        try {
            // The scaffold alone does not reproduce RouteActivity's window/insets contract.
            compose.activityRule.scenario.onActivity { activity ->
                activity.enableEdgeToEdge()
                activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            }
            compose.setContent {
                MaterialExpressiveTheme {
                    CompositionLocalProvider(
                        LocalASRState provides idleAsr,
                        LocalSettings provides settings,
                        LocalToaster provides rememberToasterState(),
                    ) {
                        val id = visible.value ?: return@CompositionLocalProvider
                        key(id) {
                            val scope = rememberCoroutineScope()
                            val input = remember { ChatInputState() }
                            val draft = remember { ChatComposerDraft(input, ChatDraftSession(id, store)) }
                            DisposableEffect(draft) {
                                draft.restoreAndObserve(scope)
                                onDispose { draft.flush() }
                            }
                            // ChatPage hosts the real composer in a Scaffold bottom bar.
                            Scaffold(
                                modifier = Modifier.fillMaxSize(),
                                bottomBar = {
                                    ChatInput(
                                        state = input,
                                        loading = id == conversationA && generation.isActive,
                                        settings = settings,
                                        assistant = settings.getCurrentAssistant(),
                                        chatModel = null,
                                        hazeState = rememberHazeState(),
                                        onUpdateChatModel = {},
                                        onUpdateAssistant = {},
                                        onMoreClick = {},
                                        onCancelClick = { error("Generation must not be cancelled while drafting") },
                                        onSendClick = {
                                            capturedEdit = requireNotNull(input.editingMessage) to input.getContents()
                                            input.resetAfterSubmit()
                                        },
                                        onLongSendClick = { error("No long-send in this fixture") },
                                    )
                                },
                            ) { contentPadding ->
                                Column(Modifier.padding(contentPadding)) {
                                    TextButton(onClick = { visible.value = conversationA }) { Text("Switch to A") }
                                    TextButton(onClick = { visible.value = conversationB }) { Text("Switch to B") }
                                    if (id == conversationA) {
                                        Text(partialResponse.value)
                                        TextButton(onClick = {
                                            input.beginEdit(sentMessage, listOf(UIMessagePart.Text(sentText)))
                                        }) { Text("Edit earlier message") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            assertTrue(generation.isActive)
            assertComposerAction(R.string.stop).assertIsEnabled()
            // Fixing Stop must not make the neighboring compact More action disappear.
            compose.onNodeWithContentDescription(context.getString(R.string.more_options))
                .assertIsDisplayed()
                .assertIsEnabled()
            compose.onNodeWithTag("chat_input").performTextReplacement(nextForA)
            assertInput(nextForA)
            assertComposerAction(R.string.send).assertIsEnabled()
            switchTo("B")
            assertInput("")
            assertComposerAction(R.string.send)
            assertEquals(nextForA, store.read(conversationA))
            assertNull(store.read(conversationB))
            compose.onNodeWithTag("chat_input").performTextReplacement(nextForB)
            compose.waitUntil(timeoutMillis = 5_000) { store.read(conversationB) == nextForB }
            compose.runOnIdle {
                assertTrue(generation.isActive)
                partialResponse.value = "A reply chunk 2"
            }

            switchTo("A")
            compose.onNodeWithText("A reply chunk 2").assertIsDisplayed()
            assertInput(nextForA)
            assertEquals(nextForB, store.read(conversationB))
            compose.onNodeWithText("Edit earlier message").performClick()
            assertInput(sentText)
            compose.onNodeWithTag("chat_input").performTextReplacement(editedText)
            assertInput(editedText)
            assertComposerAction(R.string.send).assertIsEnabled().performClick()
            assertInput(nextForA)
            compose.runOnIdle {
                assertEquals(sentMessage to listOf(UIMessagePart.Text(editedText)), capturedEdit)
            }

            // Navigate away with an unsaved edit, exercising the owner's final snapshot too.
            compose.onNodeWithText("Edit earlier message").performClick()
            compose.onNodeWithTag("chat_input").performTextReplacement("Unsaved change to earlier message")
            switchTo("B")
            assertInput(nextForB)
            assertEquals(nextForA, store.read(conversationA))
            switchTo("A")
            assertInput(nextForA)
            assertTrue(generation.isActive)
            // The empty composer must still expose the production Stop action after returning to A.
            compose.onNodeWithTag("chat_input").performTextReplacement("")
            assertComposerAction(R.string.stop).assertIsEnabled()
        } finally {
            generation.cancel()
        }
    }

    private fun switchTo(name: String) {
        compose.onNodeWithText("Switch to $name").performClick()
        compose.waitForIdle()
    }

    private fun assertComposerAction(label: Int): SemanticsNodeInteraction {
        val action = compose.onNodeWithTag("chat_send_button")
            .assertExists()
            .assert(hasContentDescription(context.getString(label)))
        try {
            action.assertIsDisplayed()
            val bounds = action.getUnclippedBoundsInRoot()
            // Allow one dp for converting from device pixels back to dp.
            assertTrue(
                "Composer action target is too small: $bounds",
                bounds.right - bounds.left >= (AccessibilityPolicy.MIN_TOUCH_TARGET_DP - 1f).dp &&
                    bounds.bottom - bounds.top >= (AccessibilityPolicy.MIN_TOUCH_TARGET_DP - 1f).dp,
            )
            return action
        } catch (failure: AssertionError) {
            var viewport = "unavailable"
            compose.activityRule.scenario.onActivity { activity ->
                val decor = activity.window.decorView
                val frame = Rect().also(decor::getWindowVisibleDisplayFrame)
                val insets = ViewCompat.getRootWindowInsets(decor)
                val ime = WindowInsetsCompat.Type.ime()
                val bars = WindowInsetsCompat.Type.systemBars()
                viewport = "decor=${decor.width}x${decor.height}, visibleFrame=$frame, " +
                    "imeVisible=${insets?.isVisible(ime)}, ime=${insets?.getInsets(ime)}, " +
                    "systemBars=${insets?.getInsets(bars)}"
            }
            val bounds = runCatching { action.getUnclippedBoundsInRoot() }.getOrNull()
            val tree = compose.onRoot(useUnmergedTree = true).printToString(maxDepth = 12)
            throw AssertionError(
                "Composer action ${context.getString(label)} not displayed; viewport: $viewport; " +
                    "unclipped action bounds: $bounds\n$tree",
                failure,
            )
        }
    }

    private fun assertInput(text: String) {
        compose.onNodeWithTag("chat_input").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(text)),
        )
    }
}
