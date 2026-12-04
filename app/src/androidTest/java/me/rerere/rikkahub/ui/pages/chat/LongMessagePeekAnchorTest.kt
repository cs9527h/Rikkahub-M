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
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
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
import me.rerere.rikkahub.ui.theme.RmSpacingTokens
import me.rerere.ui.toast.rememberToasterState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.uuid.Uuid

/**
 * RM-054：上游 `27f123daf`「长消息置顶只露底部」在 RM 窗口坐标系里的真机布局回归。
 *
 * 纯算术用例（`ChatAnchorPeekWindowTest`）只验证下标换算与补白公式；这里跑的是**真实 LazyColumn
 * 几何**：长用户消息发送后必须只露出 `AnchorPeekHeight`，且在同一会话两次换数组
 * （补齐全量 → 生成结束裁回一页）之后仍然停在**同一条消息**上，不能把偏移算到邻居上。
 *
 * 断言口径说明（别踩过的坑）：
 *  - 锚点行会被 `chatAnchorMinHeight` 补白撑到「视口高度」，行高 ≠ 消息高度，
 *    所以不能用 `row.offset + row.size` 代表消息底边，必须用消息内部的哨兵文本量真实位置；
 *  - 短消息不产生 Peek：滚动偏移就是 0，而内容区顶部有 `beforeContentPadding`，
 *    行的 `offset` 因此是 0 而不是 padding 值。
 */
@ChatWindowGate
@RunWith(AndroidJUnit4::class)
class LongMessagePeekAnchorTest {
    @get:Rule
    val compose = createComposeRule()

    private data class Snapshot(val conversation: Conversation, val loading: Boolean = false)

    private class Fixture(size: Int, userText: String, secondUserText: String? = null) {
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
        val secondUser = secondUserText?.let { node(size + 2, UIMessage.user(it)) }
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

        /** 再发一条更长的用户消息：用来证明 Peek 偏移是按量到的高度算的。 */
        fun withSecondUser(): Conversation {
            val extra = secondUser ?: error("fixture 没有配置 secondUserText")
            return full.copy(
                messageNodes = history + user + reply + extra,
                historyTotal = history.size + 3,
                historyComplete = true,
            )
        }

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

    /** 消息内部哨兵的真实屏幕位置（dp → px），用来量「消息自身」而不是被补白撑开的整行。 */
    private fun markerTop(fixture: Fixture, marker: String): Int =
        with(fixture.density) {
            compose.onAllNodesWithText(marker, substring = true, useUnmergedTree = true)
                .onFirst()
                .getUnclippedBoundsInRoot()
                .top
                .toPx()
                .roundToInt()
        }

    private fun markerBottom(fixture: Fixture, marker: String): Int =
        with(fixture.density) {
            compose.onAllNodesWithText(marker, substring = true, useUnmergedTree = true)
                .onFirst()
                .getUnclippedBoundsInRoot()
                .bottom
                .toPx()
                .roundToInt()
        }

    /**
     * 断言锚点消息停在 Peek 高度上：首行就是这条消息、量到的高度比可读区域高、
     * 首行滚动偏移正好是「量到的高度 − 露出高度」，消息最后一行落在「露出高度 + 角色间距」处，
     * 内容铺到底不留空白，且量到的高度不超过真实渲染高度（量早了会多露一截）。
     *
     * 注意：语义查询（`getUnclippedBoundsInRoot`）内部会 `waitForIdle`，**不能**放进
     * `runOnIdle {}` 里，否则会抛 IllegalStateException。所以先在测试线程取几何，再断言状态。
     */
    private fun assertPeekPinned(fixture: Fixture, stage: String, expectAtBottom: Boolean = true) {
        val startTop = markerTop(fixture, START_MARKER)
        val endBottom = markerBottom(fixture, END_MARKER)
        val (viewportTop, rootHeight) = viewportOrigin(fixture)
        compose.runOnIdle {
            val layout = fixture.list.layoutInfo
            val before = layout.beforeContentPadding
            val after = layout.afterContentPadding
            val viewport = layout.viewportSize.height - before - after
            val peek = peekPx(fixture)
            val measured = fixture.anchor.anchorMessageHeight

            assertEquals("$stage：锚点必须是刚发送的用户消息", fixture.user.id, fixture.anchor.nodeId)
            assertTrue("$stage：长消息置顶后必须真的钉住", fixture.anchor.pinned)
            val row = layout.visibleItemsInfo.firstOrNull { it.key == fixture.user.id }
            assertNotNull("$stage：置顶消息必须在首屏可见", row)
            row!!
            assertEquals("$stage：锚点消息必须是首行", fixture.list.firstVisibleItemIndex, row.index)
            assertTrue(
                "$stage：用例前提是消息比可读区域高（measured=$measured viewport=$viewport）",
                measured > viewport,
            )
            assertEquals(
                "$stage：首行滚动偏移必须等于「量到的高度 − 露出高度」（measured=$measured peek=$peek）",
                measured - peek,
                fixture.list.firstVisibleItemScrollOffset,
            )
            assertTrue("$stage：长消息必须被推到视口顶部之上（rowOffset=${row.offset}）", row.offset < 0)

            // 用例前提：语义树根节点就是列表视口，否则下面所有屏幕坐标都量错了参照物。
            assertEquals(
                "$stage：根节点必须就是列表视口（root=$rootHeight viewport=${layout.viewportSize.height}）",
                layout.viewportSize.height.toFloat(),
                rootHeight.toFloat(),
                2f,
            )
            // 行内先有一段「换人说话」的间距（用户消息跟在助手后面），消息自身还有内边距，
            // 所以「消息最后一行的位置」与 AnchorPeekHeight 之间会差一个角色间距的量级：
            //  - 锚点是末行（还没回复）时，补白撑的是整行，露出的比 peek 多一个间距；
            //  - 锚点后面有回复时，露出量落在 peek 自身附近。
            // 断言放在这条带里：既不能少露（会看不到刚发的消息），也不能多露（整个长消息糊在顶部）。
            val roleGapPx = with(fixture.density) {
                ChatLayoutRhythm.gapAbove(ChatMessageActor.Assistant, ChatMessageActor.User, RmSpacingTokens())
                    .value
                    .roundToPx()
            }
            val messageBottom = endBottom - viewportTop
            assertTrue(
                "$stage：消息底部必须停在露出高度附近（bottom=$messageBottom peek=$peek " +
                    "gap=$roleGapPx rowOffset=${row.offset} measured=$measured）",
                abs(messageBottom - peek) <= roleGapPx + 12,
            )
            // 首行必须已经滚到视口上方，否则说明没真的置顶。
            val messageTop = startTop - viewportTop
            assertTrue("$stage：消息首行必须滚到视口之上（top=$messageTop）", messageTop < 0)
            // 量到的高度不能**小于**真实渲染的文字高度：量小了会滚不够，Peek 就露多一截。
            // 反向（measured 略大于 rendered）是正常的——`ListSelectableItem` 自身有内边距，
            // 量到的是整块 item 而不是文字外接框，所以这里只锁下界，露出量本身由上面的容差带保证。
            val rendered = endBottom - startTop
            assertTrue(
                "$stage：量到的高度不能小于渲染出来的文字高度（measured=$measured rendered=$rendered）",
                measured >= rendered - 8,
            )

            // 「不留可滚动的空白」只在生成结束、窗口已裁回最近一页时成立：那时补白把内容
            // 正好铺到内容区底部。流式增长期间锚点钉在旧消息上、列表**本来就不在底部**，
            // 末行底边必然会超出内容区底边，这时候断言「铺到底」等于要求两个互斥状态同时成立。
            val last = layout.visibleItemsInfo.last()
            val lastEnd = last.offset + last.size
            val contentBottom = layout.viewportSize.height - after
            if (expectAtBottom) {
                // 方向：末行底边必须 **≥** 内容区底边（末行可能在底部被裁掉几像素）；
                // 小于它就是「内容结束得比视口早」，也就是回复下面那段滚不到头的空白。
                assertTrue(
                    "$stage：内容必须铺到内容区底部，不能留空白（lastEnd=$lastEnd limit=$contentBottom）",
                    lastEnd >= contentBottom - 2,
                )
                assertTrue(
                    "$stage：内容不能超出内容区太多，否则说明没有停在底部（lastEnd=$lastEnd limit=$contentBottom）",
                    lastEnd <= contentBottom + 16,
                )
            } else {
                // 流式期间：补白仍会把行撑到内容区底部，所以不能拿 lastEnd 判定；
                // 真正要证的是「锚点之后还有内容在长」——回复行必须已经排在锚点下面。
                assertTrue(
                    "$stage：流式期间锚点之后必须还有回复行（anchorIndex=${row.index} " +
                        "visible=${layout.visibleItemsInfo.map { it.index }}）",
                    layout.visibleItemsInfo.any { it.index > row.index },
                )
            }
        }
    }

    /**
     * 视口在屏幕上的顶部与高度。
     *
     * 用例的 harness 把 `ChatList` 铺满窗口、并且不给 `innerPadding`，所以语义树根节点就是
     * 列表视口。这里先断言这一点，再拿根节点做坐标原点——否则「消息底部距视口顶部多远」
     * 这种断言会悄悄地量错参照物。
     */
    private fun viewportOrigin(fixture: Fixture): Pair<Int, Int> {
        val bounds = compose.onRoot().getUnclippedBoundsInRoot()
        val top = with(fixture.density) { bounds.top.toPx().roundToInt() }
        val height = with(fixture.density) { (bounds.bottom - bounds.top).toPx().roundToInt() }
        return top to height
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
            val peek = peekPx(fixture)
            val row = layout.visibleItemsInfo.firstOrNull { it.key == fixture.user.id }
            assertNotNull("短消息也必须置顶", row)
            row!!
            assertEquals("锚点消息必须是首行", fixture.list.firstVisibleItemIndex, row.index)
            assertTrue(
                "用例前提是短消息不高于露出高度（measured=${fixture.anchor.anchorMessageHeight} peek=$peek）",
                fixture.anchor.anchorMessageHeight <= peek,
            )
            // 短消息不产生 Peek 偏移：滚动偏移就是 0。
            assertEquals(
                "短消息不产生 Peek 偏移，首行滚动偏移必须是 0（measured=${fixture.anchor.anchorMessageHeight}）",
                0,
                fixture.list.firstVisibleItemScrollOffset,
            )
            // 内容区顶部有 padding，行本身不会被推到容器之外。
            assertTrue("短消息不能被推到内容区之上（rowOffset=${row.offset} before=$before）", row.offset >= -before)
        }
    }

    @Test
    fun peekKeepsTheSameMessageWhileTheReplyStreams() {
        val fixture = Fixture(size = 2_000, userText = longUserText())
        show(fixture)
        send(fixture)
        assertPeekPinned(fixture, "发送后")
        // 流式增长前记下锚点位置：增长过程中它必须原地不动。
        val offsetBeforeGrowth = fixture.list.firstVisibleItemScrollOffset
        val bottomBeforeGrowth = markerBottom(fixture, END_MARKER) - viewportOrigin(fixture).first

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
        // 流式期间列表不在底部（还有回复在长），所以不要求「铺到底」，只要求
        // 锚点仍是同一条消息、露出量仍在 Peek 带内、且偏移不随回复增长而漂移。
        assertPeekPinned(fixture, "流式回复增长后", expectAtBottom = false)
        val bottomAfterGrowth = markerBottom(fixture, END_MARKER) - viewportOrigin(fixture).first
        // 偏移允许小幅变化：用户消息从「最后一条」变成「后面有回复」时，它自己那块
        // 「最后一条消息」专属的裁剪/操作行会消失，量到的高度随之变化，置顶随之重新校正 ——
        // 这是正确的重算，不是漂移。真正要求的是：仍是同一条消息、露出量仍在同一档。
        val offsetAfterGrowth = fixture.list.firstVisibleItemScrollOffset
        assertTrue(
            "流式增长期间锚点偏移只能因为锚点自身高度变化而小幅重算" +
                "（before=$offsetBeforeGrowth after=$offsetAfterGrowth）",
            abs(offsetAfterGrowth - offsetBeforeGrowth) <= 48,
        )
        assertTrue(
            "流式增长期间露出量不能明显变化（before=$bottomBeforeGrowth after=$bottomAfterGrowth）",
            abs(bottomAfterGrowth - bottomBeforeGrowth) <= 48,
        )
    }

    @Test
    fun peekExposureStaysConstantWhileTheMessageHeightChanges() {
        // Peek 必须是「算出来的」：同一次组合里先发 40 段的长消息、再发 200 段的更长消息，
        // 滚动偏移随量到的高度变化，但露出的高度都停在 AnchorPeekHeight 附近。
        val fixture = Fixture(size = 240, userText = longUserText(40, "A"), secondUserText = longUserText(200, "B"))
        show(fixture)
        send(fixture)
        val first = capturePin(fixture, fixture.user.id, "A", "第一条长消息")

        compose.runOnIdle {
            fixture.anchor.anchorNextUserMessage(fixture.snapshot.value.conversation.messageNodes)
            fixture.snapshot.value = Snapshot(fixture.withSecondUser(), loading = true)
        }
        compose.waitForIdle()
        val secondUser = requireNotNull(fixture.secondUser) { "fixture 必须带第二条用户消息" }
        val second = capturePin(fixture, secondUser.id, "B", "第二条更长的消息")

        assertTrue(
            "用例前提：两条消息高度要明显不同（first=${first.measured} second=${second.measured}）",
            second.measured > first.measured + 200,
        )
        assertTrue(
            "滚动偏移必须随高度变化，否则就是把 Peek 当固定滚动量（first=${first.offset} second=${second.offset}）",
            second.offset > first.offset + 200,
        )
        val peek = peekPx(fixture)
        assertEquals("偏移 = 量到的高度 − 露出高度（first）", first.measured - peek, first.offset)
        assertEquals("偏移 = 量到的高度 − 露出高度（second）", second.measured - peek, second.offset)
        // 两条消息的露出量落在同一档：Peek 是按高度算的，不是固定偏移量的巧合。
        val band = with(fixture.density) {
            ChatLayoutRhythm.gapAbove(ChatMessageActor.Assistant, ChatMessageActor.User, RmSpacingTokens())
                .value
                .roundToPx()
        } + 12
        assertTrue(
            "露出量必须落在同一档（first.bottom=${first.bottom} second.bottom=${second.bottom} peek=$peek band=$band）",
            abs(first.bottom - peek) <= band && abs(second.bottom - peek) <= band,
        )
    }

    private data class PinLog(val measured: Int, val offset: Int, val bottom: Int)

    /**
     * 记录一次置顶的实测结果，并顺带断言「首行就是这条消息」且「消息顶部已滚到视口之上」。
     *
     * 语义查询要留在测试线程（放进 `runOnIdle` 会抛 IllegalStateException），状态读取放 `runOnIdle`。
     */
    private fun capturePin(fixture: Fixture, expectedId: Uuid, tag: String, stage: String): PinLog {
        val messageTop = markerTop(fixture, startMarker(tag)) - viewportOrigin(fixture).first
        val messageBottom = markerBottom(fixture, endMarker(tag)) - viewportOrigin(fixture).first
        var log: PinLog? = null
        compose.runOnIdle {
            val layout = fixture.list.layoutInfo
            val firstVisible = layout.visibleItemsInfo.firstOrNull { it.index == fixture.list.firstVisibleItemIndex }
            assertEquals("$stage：首行必须是这条用户消息", expectedId, firstVisible?.key)
            assertTrue("$stage：消息顶部必须已经滚到视口之上（top=$messageTop）", messageTop < 0)
            assertTrue("$stage：长消息必须钉住", fixture.anchor.pinned)
            log = PinLog(
                measured = fixture.anchor.anchorMessageHeight,
                offset = fixture.list.firstVisibleItemScrollOffset,
                bottom = messageBottom,
            )
        }
        return requireNonNull(log, "$stage：没有取到置顶状态")
    }

    private fun <T> requireNonNull(value: T?, message: String): T {
        assertNotNull(message, value)
        return value ?: error(message)
    }

    /** 比一屏高的用户消息：哨兵放在首尾，用来量消息自身的真实位置与高度。 */
    private fun longUserText(paragraphs: Int = 120, tag: String = "MAIN"): String = buildString {
        append(startMarker(tag))
        for (index in 0 until paragraphs) {
            append("\n\nSynthetic long user paragraph line ")
            append(index)
        }
        append("\n\n")
        append(endMarker(tag))
    }

    private companion object {
        const val MAIN_TAG = "MAIN"
        fun startMarker(tag: String) = "PEEK-SENTINEL-START-$tag"
        fun endMarker(tag: String) = "PEEK-SENTINEL-END-$tag"
        val START_MARKER = startMarker(MAIN_TAG)
        val END_MARKER = endMarker(MAIN_TAG)
    }
}
