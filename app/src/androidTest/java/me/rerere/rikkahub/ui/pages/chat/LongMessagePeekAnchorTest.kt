package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.uuid.Uuid

/**
 * RM-054：上游 `27f123daf`「长消息置顶只露底部」在 RM 窗口坐标系里的真机布局回归。
 *
 * 纯算术用例（`ChatAnchorPeekWindowTest`）只验证下标换算与补白公式；这里跑的是**真实 LazyColumn
 * 几何**：长用户消息发送后必须只露出 `AnchorPeekHeight`，且在同一会话两次换数组
 * （补齐全量 → 生成结束裁回一页）之后仍然停在**同一条消息**上，不能把偏移算到邻居上。
 */
@ChatWindowGate
@RunWith(AndroidJUnit4::class)
class LongMessagePeekAnchorTest {
    @get:Rule
    val compose = createComposeRule()

    private data class Snapshot(val conversation: Conversation, val loading: Boolean = false)

    private class Fixture(size: Int, userText: String) {
        val history = List(size) { index ->
            node(
                index,
                if (index % 2 == 0) UIMessage.user("Synthetic history turn $index")
                else UIMessage.assistant("Synthetic history answer $index"),
            )
        }
        val recent = history.takeLast(ChatMessageWindowState.DEFAULT_PAGE_SIZE)
        val user = node(size, UIMessage.user(userText))
        val reply = node(size + 1, UIMessage.assistant("Synthetic reply"))
        val anchor = ChatScrollAnchorState()
        val full = Conversation(
            assistantId = Uuid.fromLongs(3L, 1L),
            title = "Synthetic long message chat",
            messageNodes = history,
        )
        val snapshot = mutableStateOf(Snapshot(windowed()))
        lateinit var list: LazyListState
        lateinit var window: ChatMessageWindowState
        lateinit var density: Density

        fun windowed(): Conversation = full.copy(
            messageNodes = recent,
            historyStart = history.size - recent.size,
            historyTotal = history.size,
            historyComplete = false,
        )

        /** 补齐全量 + 新用户消息：生产里 ensureFullHistory 之后的样子。 */
        fun withUser(): Conversation = full.copy(
            messageNodes = history + user,
            historyTotal = history.size + 1,
            historyComplete = true,
        )

        /** 生成结束裁回最近一页（含新回合）：换数组但消息内容不变。 */
        fun trimmed(): Conversation {
            val tail = full.copy(
                messageNodes = history + user + reply,
                historyTotal = history.size + 2,
                historyComplete = true,
            )
            val nodes = tail.messageNodes.takeLast(ChatMessageWindowState.DEFAULT_PAGE_SIZE)
            return tail.copy(
                messageNodes = nodes,
                historyStart = tail.messageNodes.size - nodes.size,
                historyComplete = false,
            )
        }

        private companion object {
            fun node(index: Int, message: UIMessage): MessageNode = MessageNode(
                id = Uuid.fromLongs(11L, index.toLong()),
                messages = listOf(message.copy(id = Uuid.fromLongs(12L, index.toLong()))),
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
            fixture.list = rememberLazyListState()
            fixture.density = LocalDensity.current
            val previewList = rememberLazyListState()
            val window = remember { ChatMessageWindowState(fixture.recent.size) }
            fixture.window = window
            val selection = remember { ChatSelectionState() }
            val current = fixture.snapshot.value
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
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    /** 与 ChatVM 一致：先请求下一个真实用户消息的锚点，再补齐全量后追加消息。 */
    private fun send(fixture: Fixture) {
        compose.runOnIdle {
            fixture.anchor.anchorNextUserMessage(fixture.snapshot.value.conversation.messageNodes)
            fixture.snapshot.value = Snapshot(fixture.full, loading = true)
        }
        compose.waitForIdle()
        compose.runOnIdle { fixture.snapshot.value = Snapshot(fixture.withUser(), loading = true) }
        compose.waitForIdle()
    }

    private fun finishReply(fixture: Fixture) {
        compose.runOnIdle { fixture.snapshot.value = Snapshot(fixture.trimmed(), loading = false) }
        compose.waitForIdle()
    }

    private fun peekPx(fixture: Fixture): Int = with(fixture.density) { AnchorPeekHeight.roundToPx() }

    /**
     * 断言锚点消息停在 Peek 高度上：首行就是这条消息、它比可读区域高、底部刚好露出
     * [AnchorPeekHeight]，且列表到底不再有多余空白。
     */
    private fun assertPeekPinned(fixture: Fixture, stage: String) = compose.runOnIdle {
        val layout = fixture.list.layoutInfo
        val before = layout.beforeContentPadding
        val after = layout.afterContentPadding
        val viewport = layout.viewportSize.height - before - after
        val peek = peekPx(fixture)

        assertEquals("$stage：锚点必须是刚发送的用户消息", fixture.user.id, fixture.anchor.nodeId)
        assertTrue("$stage：长消息置顶后必须真的钉住", fixture.anchor.pinned)
        val row = layout.visibleItemsInfo.firstOrNull { it.key == fixture.user.id }
        assertNotNull("$stage：置顶消息必须在首屏可见", row)
        row!!
        assertEquals("$stage：锚点消息必须是首行", fixture.list.firstVisibleItemIndex, row.index)
        assertTrue(
            "$stage：用例前提是消息比可读区域高（row=${row.size} viewport=$viewport）",
            row.size > viewport,
        )
        val bottomInList = row.offset + row.size
        assertTrue(
            "$stage：用户消息底部必须停在 Peek 高度处（bottom=${bottomInList - before} peek=$peek rowOffset=${row.offset}）",
            abs(bottomInList - before - peek) <= 2,
        )
        val last = layout.visibleItemsInfo.last()
        assertTrue(
            "$stage：内容必须正好铺到底，不能留可滚动的空白（lastEnd=${last.offset + last.size} " +
                "limit=${layout.viewportSize.height - after}）",
            last.offset + last.size <= layout.viewportSize.height - after + 2,
        )
    }

    @Test
    fun longUserTurnExposesOnlyThePeekAndSurvivesTheTrimAfterGenerationEnd() {
        val fixture = Fixture(size = 10_000, userText = longUserText())
        show(fixture)
        send(fixture)
        assertPeekPinned(fixture, "发送后")

        finishReply(fixture)
        // 生成结束把数组裁回最近一页：行号换了坐标系，Peek 仍要落在同一条用户消息上。
        assertPeekPinned(fixture, "裁剪后")
    }

    @Test
    fun shortUserTurnLandsOnTheViewportTopWithoutPeek() {
        val fixture = Fixture(size = 240, userText = "Synthetic short user turn")
        show(fixture)
        send(fixture)

        compose.runOnIdle {
            val layout = fixture.list.layoutInfo
            val before = layout.beforeContentPadding
            val row = layout.visibleItemsInfo.firstOrNull { it.key == fixture.user.id }
            assertNotNull("短消息也必须置顶", row)
            row!!
            assertEquals("锚点消息必须是首行", fixture.list.firstVisibleItemIndex, row.index)
            assertTrue(
                "短消息不产生 Peek 偏移，首行应贴在内容区顶部（offset=${row.offset} before=$before）",
                abs(row.offset - before) <= 2,
            )
        }
    }

    @Test
    fun peekKeepsTheSameMessageWhileTheReplyStreams() {
        val fixture = Fixture(size = 2_000, userText = longUserText())
        show(fixture)
        send(fixture)
        assertPeekPinned(fixture, "发送后")

        // 流式回复变高：末尾节点补白重算，锚点不能被顶离 Peek 位置。
        compose.runOnIdle {
            val reply = fixture.reply.copy(
                messages = listOf(
                    fixture.reply.currentMessage.copy(
                        parts = listOf(
                            UIMessagePart.Text(
                                List(12) { "Synthetic streaming line $it." }.joinToString("\n\n"),
                            ),
                        ),
                    ),
                ),
            )
            fixture.snapshot.value = Snapshot(
                fixture.full.copy(
                    messageNodes = fixture.history + fixture.user + reply,
                    historyTotal = fixture.history.size + 2,
                ),
                loading = true,
            )
        }
        compose.waitForIdle()
        assertPeekPinned(fixture, "流式回复增长后")
    }

    /** 比一屏高的用户消息：每行都独立成段，保证测量出来的高度远超视口。 */
    private fun longUserText(): String = List(120) { "Synthetic long user paragraph line $it." }.joinToString("\n\n")
}
