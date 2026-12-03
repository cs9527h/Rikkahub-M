package me.rerere.rikkahub.ui.pages.chat

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.chat.ChatDraftSession
import me.rerere.rikkahub.data.chat.ChatDraftStore
import me.rerere.rikkahub.data.chat.SharedPreferencesChatDraftStore
import me.rerere.rikkahub.ui.hooks.ChatComposerDraft
import me.rerere.rikkahub.ui.hooks.ChatInputState
import me.rerere.rikkahub.ui.hooks.FlushChatDraftOnStop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class ChatDraftStopLifecycleTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun stopFlushesTheLatestNormalDraftWithoutRevivingSentText() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val prefs = SharedPreferencesChatDraftStore(context)
        val conversationId = Uuid.random().toString()
        val scopeJob = SupervisorJob()
        val scope = CoroutineScope(scopeJob + Dispatchers.Main.immediate)
        val input = ChatInputState()
        val writes = mutableListOf<String>()
        val store = object : ChatDraftStore by prefs {
            override fun writeNow(conversationId: String, text: String) {
                prefs.writeNow(conversationId, text)
                writes += text
            }
        }
        val draft = ChatComposerDraft(input, ChatDraftSession(conversationId, store))
        lateinit var owner: LifecycleOwner
        lateinit var lifecycle: LifecycleRegistry

        try {
            prefs.writeNow(conversationId, "Previously persisted synthetic draft")
            compose.setContent {
                val testOwner = remember {
                    object : LifecycleOwner {
                        override val lifecycle = LifecycleRegistry(this).also {
                            it.currentState = Lifecycle.State.RESUMED
                        }
                    }.also {
                        owner = it
                        lifecycle = it.lifecycle
                    }
                }
                CompositionLocalProvider(LocalLifecycleOwner provides testOwner) {
                    FlushChatDraftOnStop(draft::flushBeforeStop)
                }
            }
            compose.runOnIdle {
                draft.restoreAndObserve(scope)
                assertEquals(Lifecycle.State.RESUMED, owner.lifecycle.currentState)
                assertEquals("Previously persisted synthetic draft", input.textContent.text.toString())
                val newest = "Newest synthetic draft typed just before backgrounding"
                // Mutation and ON_STOP are one main-thread turn: the 400 ms collector cannot save
                // this input before the lifecycle callback, regardless of wall-clock speed.
                input.setMessageText(newest)
                assertEquals("Previously persisted synthetic draft", prefs.read(conversationId))
                lifecycle.currentState = Lifecycle.State.CREATED
                assertEquals(newest, prefs.read(conversationId))
                assertEquals(listOf(newest), writes)

                lifecycle.currentState = Lifecycle.State.RESUMED
                input.beginEdit(Uuid.random(), listOf(UIMessagePart.Text("Earlier sent synthetic text")))
                input.setMessageText("Unsaved edit to the earlier message")
                lifecycle.currentState = Lifecycle.State.CREATED
                assertEquals(newest, prefs.read(conversationId))
                assertEquals("Unchanged drafts need no synchronous write", listOf(newest), writes)
                input.cancelEdit()
                assertEquals(newest, input.textContent.text.toString())

                lifecycle.currentState = Lifecycle.State.RESUMED
                input.resetAfterSubmit()
                lifecycle.currentState = Lifecycle.State.CREATED
                assertNull(prefs.read(conversationId))
                assertEquals(listOf(newest, ""), writes)

                // Lose the old composer/observer, as would happen before a later restore.
                scopeJob.cancel()
                val freshSession = ChatDraftSession(conversationId, SharedPreferencesChatDraftStore(context))
                assertNull(freshSession.restoreInto("", editing = false))
            }
        } finally {
            scopeJob.cancel()
            prefs.clear(conversationId)
        }
    }
}
