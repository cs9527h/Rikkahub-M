package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.MutableWindowInsets
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.rerere.rikkahub.ui.components.message.rememberThrottledStreamingText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

/**
 * RM-002 / RM-004 全回合回归：进入长会话 → 发送（尾窗换全量）→ 流式追加 → 生成结束裁回一页。
 *
 * 与 [ChatWindowScrollRegressionTest] 不同，这里跑的是**连续**的一整轮，并且包含裁剪那一步：
 * 用户报告的正是「发送后跳回较早历史，生成结束又跳回底部」。真实 LazyColumn + 真实
 * [ChatMessageWindowState]，管线与 ChatList 一致（rebase → subList → items(key=id) → 顶部行偏移）。
 */
@ChatWindowGate
@RunWith(AndroidJUnit4::class)
class LongChatSendLifecycleTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val pageSize = ChatMessageWindowState.DEFAULT_PAGE_SIZE

    private fun ids(range: IntRange): List<String> = range.map { "m$it" }

    @Composable
    private fun Harness(
        nodes: List<String>,
        historyStart: Int,
        complete: Boolean,
        following: Boolean,
        window: ChatMessageWindowState,
        anchorId: String?,
        listState: LazyListState,
    ) {
        window.rebaseHistory(historyStart, nodes.size, hasOlderHistory = !complete && historyStart > 0)
        LaunchedEffect(nodes.size) { window.sync(nodes.size, atBottom = following) }
        LaunchedEffect(anchorId, nodes.size) {
            val index = nodes.indexOf(anchorId ?: return@LaunchedEffect)
            if (index >= 0) window.ensureVisible(index, nodes.size)
        }
        if (complete) {
            LaunchedEffect(nodes.size) { window.completeHistory(nodes.size) }
        }
        val start = window.start.coerceAtMost(nodes.size)
        val end = (start + window.pageSize).coerceAtMost(nodes.size)
        val topOffset = window.topOffset
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().testTag("messages"),
        ) {
            if (topOffset != 0) {
                item(key = "load-earlier") { Text("load earlier") }
            }
            itemsIndexed(nodes.subList(start, end), key = { _, id -> id }) { _, id ->
                Text(text = id, modifier = Modifier.fillMaxWidth().height(40.dp))
            }
        }
    }

    private fun assertNearLatest(
        window: ChatMessageWindowState,
        nodes: Int,
        historyStart: Int,
        listState: LazyListState,
        phase: String,
    ) {
        val localStart = window.start.coerceAtMost(nodes)
        val end = (localStart + window.pageSize).coerceAtMost(nodes)
        assertTrue("$phase：窗口为空 start=$localStart end=$end", end > localStart)
        // 全局第一条可见 = historyStart + start + (LazyColumn 下标 - 顶部行偏移)
        val firstVisibleGlobal = historyStart + localStart +
            (listState.firstVisibleItemIndex - window.topOffset).coerceAtLeast(0)
        assertTrue(
            "$phase：跳回早期历史，firstVisibleGlobal=$firstVisibleGlobal（start=$localStart）",
            firstVisibleGlobal >= nodes - window.pageSize - 2,
        )
    }

    @Test
    fun sendThenStreamThenFinishStaysOnTheLatestPage() {
        val window = ChatMessageWindowState(initialCount = pageSize)
        lateinit var listState: LazyListState
        var nodes by mutableStateOf(ids(9_880..9_999))
        var historyStart by mutableIntStateOf(9_880)
        var complete by mutableStateOf(false)
        var following by mutableStateOf(true)
        var anchor by mutableStateOf<String?>(null)

        composeRule.setContent {
            listState = rememberLazyListState()
            Harness(nodes, historyStart, complete, following, window, anchor, listState)
        }
        composeRule.waitForIdle()
        assertEquals(0, window.start)
        composeRule.waitForIdle()

        // 1. 发送：ensureFullHistory 换成全量，新用户消息追加到末尾
        composeRule.runOnUiThread {
            nodes = ids(0..9_999) + "m10000"
            historyStart = 0
            complete = true
            anchor = "m10000"
        }
        composeRule.waitForIdle()
        assertTrue("发送后窗口应落在最近一页，实际 ${window.start}", window.start >= 9_879)
        assertNearLatest(window, nodes.size, historyStart, listState, "发送后")

        // 2. 流式追加：助手节点边输出边长出来
        for (step in 1..3) {
            composeRule.runOnUiThread { nodes = nodes + "a$step" }
            composeRule.waitForIdle()
            assertNearLatest(window, nodes.size, historyStart, listState, "流式第 $step 步")
        }

        // 3. 生成结束裁回最近一页：数组变短、historyStart 跟着后移。这里保留真实节点 id，
        //    才能验证 LazyColumn 在键仍然存在时不会因为换数组跳走。
        val total = nodes.size
        val fullBeforeTrim = nodes
        composeRule.runOnUiThread {
            nodes = nodes.takeLast(pageSize)
            historyStart = total - pageSize
            complete = false
            anchor = null
        }
        composeRule.waitForIdle()
        assertEquals(0, window.start)
        assertNearLatest(window, nodes.size, historyStart, listState, "生成结束裁剪后")

        // 4. 再次发送：又从一页换回全量（数据库里的全量包含裁剪掉的节点），仍应停在最新一页
        composeRule.runOnUiThread {
            nodes = fullBeforeTrim + "m$total"
            historyStart = 0
            complete = true
            anchor = "m$total"
        }
        composeRule.waitForIdle()
        assertNearLatest(window, nodes.size, historyStart, listState, "再次发送后")
    }

    @Test
    fun regeneratedMessageDiscardsPreviousSampleAndFinalTextBypassesNextTick() {
        val original = Uuid.random()
        val regenerated = Uuid.random()
        val selectedMessage = mutableStateOf(original)
        val rawText = mutableStateOf("old branch")
        val loading = mutableStateOf(true)
        composeRule.setContent {
            // The outer composition slot stays the same, like the node-keyed LazyColumn row.
            Text(
                rememberThrottledStreamingText(
                    text = rawText.value,
                    streaming = loading.value,
                    intervalMillis = 1_000L,
                    messageId = selectedMessage.value,
                )
            )
        }
        composeRule.onNodeWithText("old branch").assertIsDisplayed()
        composeRule.mainClock.autoAdvance = false

        composeRule.runOnIdle { rawText.value = "old branch sampled text" }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("old branch").assertIsDisplayed()

        composeRule.runOnIdle {
            selectedMessage.value = regenerated
            rawText.value = "new branch first chunk"
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("new branch first chunk").assertIsDisplayed()
        composeRule.onNodeWithText("old branch").assertDoesNotExist()

        composeRule.runOnIdle {
            rawText.value = "new branch first chunk and final suffix"
            loading.value = false
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("new branch first chunk and final suffix").assertIsDisplayed()
    }

    @Test
    fun streamingSamplerPublishesAQuietTailBeforeGenerationFinishes() {
        val messageId = Uuid.random()
        val rawText = mutableStateOf("stream starts")
        composeRule.setContent {
            Text(
                rememberThrottledStreamingText(
                    text = rawText.value,
                    streaming = true,
                    intervalMillis = 1_000L,
                    messageId = messageId,
                ),
            )
        }
        composeRule.onNodeWithText("stream starts").assertIsDisplayed()
        composeRule.mainClock.autoAdvance = false

        composeRule.runOnIdle { rawText.value = "stream starts + early chunk" }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(200)
        composeRule.onNodeWithText("stream starts").assertIsDisplayed()
        composeRule.runOnIdle { rawText.value = "stream starts + early chunk + quiet tail" }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("stream starts").assertIsDisplayed()

        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("stream starts + early chunk + quiet tail").assertIsDisplayed()
        composeRule.onNodeWithText("stream starts + early chunk").assertDoesNotExist()
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Test
    fun imeFollowerSurvivesUserScrollAndDoesNotReplaySuppressedInsets() {
        val keyboard = MutableWindowInsets(WindowInsets(bottom = 24))
        val observedBottom = AtomicInteger()
        val userScrollStarted = CompletableDeferred<Unit>()
        val releaseUserScroll = CompletableDeferred<Unit>()
        val anchor = ChatScrollAnchorState()
        val rowHeight = 150.dp
        lateinit var list: LazyListState
        lateinit var scope: CoroutineScope
        var rowHeightPx = 0

        composeRule.setContent {
            rowHeightPx = with(LocalDensity.current) { rowHeight.roundToPx() }
            list = rememberLazyListState(initialFirstVisibleItemIndex = 6)
            scope = rememberCoroutineScope()
            val observedInsets = remember {
                object : WindowInsets by keyboard {
                    override fun getBottom(density: Density): Int =
                        keyboard.getBottom(density).also(observedBottom::set)
                }
            }
            anchor.ImeAutoScroller(list, observedInsets)
            LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
                items(100) { Box(Modifier.fillMaxWidth().height(rowHeight)) }
            }
        }

        fun listOffset() = list.firstVisibleItemIndex * rowHeightPx + list.firstVisibleItemScrollOffset

        composeRule.waitUntil(3_000) { observedBottom.get() == 24 }
        val baseline = composeRule.runOnIdle { listOffset() }
        try {
            composeRule.runOnIdle {
                scope.launch {
                    // Acquire the real LazyList scroll mutex at the same priority as a pointer drag.
                    list.scroll(MutatePriority.UserInput) {
                        userScrollStarted.complete(Unit)
                        releaseUserScroll.await()
                    }
                }
            }
            composeRule.waitUntil(3_000) { userScrollStarted.isCompleted && list.isScrollInProgress }

            composeRule.runOnIdle { keyboard.insets = WindowInsets(bottom = 124) }
            composeRule.waitUntil(3_000) { observedBottom.get() == 124 }
            composeRule.runOnIdle {
                assertEquals("IME must not move the list during the drag", baseline, listOffset())
                assertTrue(list.isScrollInProgress)
                releaseUserScroll.complete(Unit)
            }
            composeRule.waitUntil(3_000) { !list.isScrollInProgress }

            composeRule.runOnIdle { keyboard.insets = WindowInsets(bottom = 154) }
            composeRule.waitUntil(3_000) { listOffset() == baseline + 30 }
            assertEquals(154, observedBottom.get())

            composeRule.runOnIdle { keyboard.insets = WindowInsets(bottom = 144) }
            composeRule.waitUntil(3_000) { listOffset() == baseline + 20 }
        } finally {
            releaseUserScroll.complete(Unit)
        }
    }
}
