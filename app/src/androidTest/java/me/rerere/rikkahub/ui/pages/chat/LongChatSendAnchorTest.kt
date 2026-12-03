package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.chrisbanes.haze.rememberHazeState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.ui.toast.rememberToasterState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class LongChatSendAnchorTest {
    @get:Rule val compose = createComposeRule()

    private enum class Stage { WINDOW, BACKFILLED, SENT, STREAMING, FINISHED }

    private data class Snapshot(val conversation: Conversation, val loading: Boolean = false, val stage: Stage = Stage.WINDOW)
    private data class Viewport(val stage: Stage, val visibleMessages: List<Uuid>)
    private data class OlderPage(val previousStart: Int, val newStart: Int, val insertedCount: Int)

    private class Fixture(size: Int) {
        val history = List(size) { index -> historyMessage(index) }
        val recent = history.takeLast(ChatMessageWindowState.DEFAULT_PAGE_SIZE)
        val visibleTail = recent.mapTo(mutableSetOf()) { it.id }
        val user = node(size, UIMessage.user("Synthetic newly sent user turn"))
        val response = node(size + 1, UIMessage.assistant("Synthetic streamed reply"))
        val anchor = ChatScrollAnchorState()
        val full = Conversation(
            assistantId = Uuid.fromLongs(3L, 1L),
            title = "Synthetic long chat",
            messageNodes = history,
        )
        val snapshot = mutableStateOf(
            Snapshot(
                full.copy(
                    messageNodes = recent,
                    historyStart = size - recent.size,
                    historyTotal = size,
                    historyComplete = false,
                ),
            ),
        )
        val observations = mutableListOf<Viewport>()
        val olderPages = mutableListOf<OlderPage>()
        val navigationTarget = mutableStateOf<Uuid?>(null)
        val navigationResults = mutableListOf<Uuid>()
        var refillRequests = 0
        var completedNavigations = 0
        lateinit var list: LazyListState
        lateinit var window: ChatMessageWindowState

        private companion object {
            private fun node(index: Int, message: UIMessage): MessageNode = MessageNode(
                id = Uuid.fromLongs(11L, index.toLong()),
                messages = listOf(message.copy(id = Uuid.fromLongs(12L, index.toLong()))),
            )

            private fun historyMessage(index: Int): MessageNode = node(
                index,
                if (index % 2 == 0) UIMessage.user("Synthetic history turn $index")
                else UIMessage.assistant("Synthetic history answer $index"),
            )
        }
    }

    private fun show(fixture: Fixture) {
        compose.setContent {
            val settings = remember {
                Settings(
                    init = true,
                    assistants = emptyList(),
                    providers = emptyList(),
                    displaySetting = DisplaySetting(
                        enableAutoScroll = true,
                        showMessageJumper = false,
                        showUserAvatar = false,
                        showTokenUsage = false,
                    ),
                )
            }
            val navigator = remember { Navigator(mutableListOf()) }
            fixture.list = rememberLazyListState(initialFirstVisibleItemIndex = fixture.recent.size - 4)
            val previewList = rememberLazyListState()
            // ChatPage retains this window across refill, and the merged ChatList runs the
            // production rebase from Conversation.historyStart. Do not pre-rebase in the fixture.
            val window = remember { ChatMessageWindowState(fixture.recent.size) }
            fixture.window = window
            val selection = remember { ChatSelectionState() }
            LaunchedEffect(fixture) {
                snapshotFlow {
                    Viewport(
                        fixture.snapshot.value.stage,
                        fixture.list.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Uuid },
                    )
                }.collect { fixture.observations += it }
            }
            val current = fixture.snapshot.value
            ChatMessageNavigation(
                targetId = fixture.navigationTarget.value,
                conversation = current.conversation,
                window = window,
                listState = fixture.list,
                loadFullHistory = {
                    fixture.refillRequests++
                    fixture.snapshot.value = Snapshot(fixture.full, stage = Stage.BACKFILLED)
                },
                onTargetResolved = { fixture.navigationResults += it.id },
                onComplete = {
                    fixture.completedNavigations++
                    fixture.navigationTarget.value = null
                },
            )
            MaterialExpressiveTheme {
                CompositionLocalProvider(
                    LocalSettings provides settings,
                    LocalNavController provides navigator,
                    LocalToaster provides rememberToasterState(),
                ) {
                    Box(Modifier.fillMaxSize()) {
                        ChatList(
                            innerPadding = PaddingValues(),
                            conversation = current.conversation,
                            state = fixture.list,
                            previewListState = previewList,
                            messageWindow = window,
                            selectionState = selection,
                            scrollAnchor = fixture.anchor,
                            loading = current.loading,
                            previewMode = false,
                            onPreviewModeChange = {},
                            settings = settings,
                            hazeState = rememberHazeState(),
                            onLoadOlderHistory = {
                                // Simulate only the repository's preceding page. The actual ChatList
                                // callback remains responsible for window rebasing and viewport movement.
                                val current = fixture.snapshot.value
                                val previousStart = current.conversation.historyStart
                                val newStart = (previousStart - fixture.recent.size).coerceAtLeast(0)
                                val older = fixture.history.subList(newStart, previousStart)
                                if (older.isEmpty()) {
                                    false
                                } else {
                                    fixture.olderPages += OlderPage(previousStart, newStart, older.size)
                                    fixture.snapshot.value = current.copy(
                                        conversation = current.conversation.copy(
                                            messageNodes = older + current.conversation.messageNodes,
                                            historyStart = newStart,
                                            historyTotal = fixture.history.size,
                                            historyComplete = newStart == 0,
                                        ),
                                    )
                                    true
                                }
                            },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun startSend(fixture: Fixture) {
        // ChatVM requests a pending user anchor before ChatService refills full history.
        compose.runOnIdle {
            fixture.anchor.anchorNextUserMessage(fixture.snapshot.value.conversation.messageNodes)
            fixture.snapshot.value = Snapshot(fixture.full, loading = true, stage = Stage.BACKFILLED)
        }
        compose.waitForIdle()
        compose.runOnIdle {
            assertTrue(fixture.anchor.awaitingUserMessage)
            fixture.snapshot.value = Snapshot(
                fixture.full.copy(
                    messageNodes = fixture.history + fixture.user,
                    historyTotal = fixture.history.size + 1,
                ),
                loading = true,
                stage = Stage.SENT,
            )
        }
        compose.waitForIdle()
    }

    private fun renderReply(fixture: Fixture, finished: Boolean) {
        compose.runOnIdle {
            val text = if (finished) "Final synthetic reply." else
                List(6) { "Synthetic streaming output grows line $it." }.joinToString("\n\n")
            val reply = fixture.response.copy(
                messages = listOf(fixture.response.currentMessage.copy(parts = listOf(UIMessagePart.Text(text)))),
            )
            fixture.snapshot.value = Snapshot(
                fixture.full.copy(
                    messageNodes = fixture.history + fixture.user + reply,
                    historyTotal = fixture.history.size + 2,
                ),
                loading = !finished,
                stage = if (finished) Stage.FINISHED else Stage.STREAMING,
            )
        }
        compose.waitForIdle()
    }

    private fun assertPinned(fixture: Fixture) = compose.runOnIdle {
        assertEquals(fixture.user.id, fixture.anchor.nodeId)
        assertTrue("new user turn must own the automatic anchor", fixture.anchor.pinned)
        assertTrue(
            "the new user turn must remain visible across response reshaping",
            fixture.list.layoutInfo.visibleItemsInfo.any { it.key == fixture.user.id },
        )
    }

    private fun firstVisibleKey(list: LazyListState): Any? =
        list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }?.key

    private fun dragTowardOlderMessages() {
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performTouchInput { swipeDown(durationMillis = 420) }
        compose.waitForIdle()
    }

    private fun readEarlierDatabasePage(fixture: Fixture) {
        // Give ChatList a real manual drag before jumping to its history affordance.
        // We do not manipulate ChatMessageWindowState or restore the viewport for it.
        dragTowardOlderMessages()
        compose.runOnIdle { fixture.list.requestScrollToItem(0) }
        compose.waitForIdle()
        compose.onNodeWithText("加载更早的消息").performClick()
        compose.waitForIdle()

        compose.runOnIdle {
            val olderStart = fixture.history.size - fixture.recent.size * 2
            val recentStart = fixture.history.size - fixture.recent.size
            assertEquals(
                "the real pagination control must publish exactly one preceding database page",
                listOf(OlderPage(recentStart, olderStart, fixture.recent.size)),
                fixture.olderPages,
            )
            assertEquals(olderStart, fixture.snapshot.value.conversation.historyStart)
            val older = fixture.history.subList(olderStart, recentStart).map { it.id }.toSet()
            val visibleKeys = fixture.list.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Uuid }
            val diagnostic = "historyStart=$olderStart, windowStart=${fixture.window.start}, " +
                "topOffset=${fixture.window.topOffset}, firstLazyIndex=${fixture.list.firstVisibleItemIndex}, " +
                "visibleGlobalIndices=${visibleKeys.map { key -> fixture.history.indexOfFirst { it.id == key } }}"
            assertTrue(
                "the real pagination control must place the viewport on the older page: $diagnostic",
                visibleKeys.any { it in older },
            )
            assertTrue(
                "the new-turn target is beyond the currently rendered slice: $diagnostic",
                visibleKeys.none { it in fixture.visibleTail },
            )
        }
    }

    @Test
    fun longHistoryRefillSendStreamAndEndKeepTheNewTurnAndAvoidOldHistory() {
        val fixture = Fixture(10_000)
        show(fixture)
        startSend(fixture)
        assertPinned(fixture)

        renderReply(fixture, finished = false)
        assertPinned(fixture)
        renderReply(fixture, finished = true)
        assertPinned(fixture)

        compose.runOnIdle {
            val afterRefill = fixture.observations.filter { it.stage != Stage.WINDOW }
            assertTrue("assertions must see real laid-out rows", afterRefill.any { it.visibleMessages.isNotEmpty() })
            val allowed = fixture.visibleTail + fixture.user.id + fixture.response.id
            assertTrue(
                "backfill must not momentarily display old-history row keys",
                afterRefill.flatMap { it.visibleMessages }.all { it in allowed },
            )
        }
    }

    @Test
    fun anchorInTheLoadedDatabaseWindowIncludesTheLoadEarlierRow() {
        val fixture = Fixture(10_000)
        show(fixture)
        val target = fixture.recent[fixture.recent.lastIndex - 1]
        compose.runOnIdle {
            assertEquals("the source still has an unloaded older page", Stage.WINDOW, fixture.snapshot.value.stage)
            fixture.anchor.anchorTurnOf(fixture.recent, fixture.recent.last().currentMessage.id)
        }
        compose.waitForIdle()

        compose.runOnIdle {
            assertEquals(target.id, fixture.anchor.nodeId)
            assertTrue(fixture.anchor.pinned)
            assertEquals(
                "the earlier-history header must not cause a one-item landing error",
                target.id,
                firstVisibleKey(fixture.list),
            )
        }
    }

    @Test
    fun searchDeepLinkWaitsForTheRefillAndKeepsTheExactNodeVisibleOnAppend() {
        val fixture = Fixture(20_000)
        val target = fixture.history[8_400]
        fixture.navigationTarget.value = target.id
        show(fixture)

        compose.runOnIdle {
            assertEquals(1, fixture.refillRequests)
            assertEquals(1, fixture.completedNavigations)
            assertEquals(listOf(target.id), fixture.navigationResults)
            assertEquals("refill must land on the stable node key", target.id, firstVisibleKey(fixture.list))
            fixture.snapshot.value = Snapshot(
                fixture.full.copy(messageNodes = fixture.history + fixture.user),
                loading = true,
                stage = Stage.STREAMING,
            )
        }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals("an appended node must not replace the reading page", target.id, firstVisibleKey(fixture.list))
        }
    }

    @Test
    fun removedSearchTargetCompletesWithoutScrollingToAnUnrelatedRow() {
        val fixture = Fixture(1_000)
        show(fixture)
        compose.runOnIdle {
            fixture.navigationTarget.value = Uuid.fromLongs(11L, 20_000L)
        }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(1, fixture.refillRequests)
            assertEquals(1, fixture.completedNavigations)
            assertTrue(fixture.navigationResults.isEmpty())
            val visible = firstVisibleKey(fixture.list)
            assertTrue(visible is Uuid && visible in fixture.visibleTail)
        }
    }

    @Test
    fun manualDragWhileStreamingDoesNotSnapBackWhenTheTwentyThousandItemReplyEnds() {
        val fixture = Fixture(20_000)
        show(fixture)
        readEarlierDatabasePage(fixture)
        startSend(fixture)
        assertPinned(fixture)
        renderReply(fixture, finished = false)
        assertPinned(fixture)

        dragTowardOlderMessages()
        val readingKey = compose.runOnIdle {
            assertFalse("a real drag must relinquish the automatic pin", fixture.anchor.pinned)
            firstVisibleKey(fixture.list).also {
                assertTrue("the user should be reading an earlier recent row", it is Uuid && it in fixture.visibleTail)
                assertNotEquals(fixture.user.id, it)
            }
        }

        renderReply(fixture, finished = true)
        compose.runOnIdle {
            assertFalse(fixture.anchor.pinned)
            assertEquals("finishing generation must respect the manual reading position", readingKey, firstVisibleKey(fixture.list))
        }
    }
}
