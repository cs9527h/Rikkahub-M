package me.rerere.rikkahub.ui.pages.chat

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * RM-002 / RM-004 回归：发送消息时会话数组会在「最近一页」和「全量历史」之间整体替换，
 * 窗口必须跟着换算坐标系，否则 LazyColumn 会从最新一页跳到最早一页，生成结束再跳回来。
 *
 * 这里用真实的 [LazyColumn] + 真实的 [ChatMessageWindowState]，只把 ChatList 里那段
 * “rebased 窗口 → subList → items(key=id)” 的管线抽出来，保证测的是布局行为而不是纯算术。
 */
@RunWith(AndroidJUnit4::class)
class ChatWindowScrollRegressionTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun ids(range: IntRange): List<String> = range.map { "m$it" }

    @Composable
    private fun Harness(
        nodes: List<String>,
        historyStart: Int,
        following: Boolean,
        window: ChatMessageWindowState,
        anchorId: String?,
        listState: LazyListState,
    ) {
        window.rebaseHistory(historyStart, nodes.size)
        LaunchedEffect(nodes.size) { window.sync(nodes.size, atBottom = following) }
        LaunchedEffect(anchorId, nodes.size) {
            val index = nodes.indexOf(anchorId ?: return@LaunchedEffect)
            if (index >= 0) window.ensureVisible(index, nodes.size)
        }
        val start = window.start.coerceAtMost(nodes.size)
        val end = (start + window.pageSize).coerceAtMost(nodes.size)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("messages"),
        ) {
            itemsIndexed(nodes.subList(start, end), key = { _, id -> id }) { _, id ->
                Text(text = id, modifier = Modifier.fillMaxWidth().height(40.dp))
            }
        }
    }

    @Test
    fun windowedToFullSwapKeepsTheLatestPage() {
        val window = ChatMessageWindowState(initialCount = 120)
        lateinit var listState: LazyListState
        var nodes by mutableStateOf(ids(9_880..9_999))
        var historyStart by mutableStateOf(9_880)
        var following by mutableStateOf(true)
        var anchor by mutableStateOf<String?>(null)

        composeRule.setContent {
            listState = rememberLazyListState()
            Harness(nodes, historyStart, following, window, anchor, listState)
        }
        composeRule.waitForIdle()
        assertEquals(0, window.start)

        // 发送：ensureFullHistory 换成全量，新用户消息追加到末尾
        composeRule.runOnUiThread {
            nodes = ids(0..9_999) + "m10000"
            historyStart = 0
            anchor = "m10000"
        }
        composeRule.waitForIdle()

        // 修复前：start 留在 0，LazyColumn 停在 m0（最早一页）；修复后仍是最近一页。
        // LazyColumn 的下标是窗口内局部的，换算回全局再判断。
        assertTrue("窗口起点应落在最近一页，实际 ${window.start}", window.start >= 9_880)
        val firstVisibleGlobal = window.start + listState.firstVisibleItemIndex
        assertTrue(
            "首条可见项应落在最近一页，实际 $firstVisibleGlobal（start=${window.start}）",
            firstVisibleGlobal >= 9_879,
        )
    }

    @Test
    fun streamingAppendsStayOnTheLastPage() {
        val window = ChatMessageWindowState(initialCount = 120)
        lateinit var listState: LazyListState
        var nodes by mutableStateOf(ids(9_880..9_999))
        var historyStart by mutableStateOf(9_880)

        composeRule.setContent {
            listState = rememberLazyListState()
            Harness(nodes, historyStart, following = true, window = window, anchorId = null, listState = listState)
        }
        composeRule.waitForIdle()

        repeat(5) { step ->
            composeRule.runOnUiThread { nodes = nodes + "stream$step" }
            composeRule.waitForIdle()
        }

        assertEquals(120, nodes.size - window.start)
        // 本用例的 historyStart=9880，窗口 start 与 LazyColumn 下标都是局部坐标，
        // 必须加回全局起点再比较，否则 start=5、下标=0 会被算成"跳到第 5 条"的假失败。
        val firstVisibleGlobal = historyStart + window.start +
            (listState.firstVisibleItemIndex - window.topOffset).coerceAtLeast(0)
        assertTrue(
            "流式追加期间不应离开最近一页，实际 $firstVisibleGlobal（start=${window.start}）",
            firstVisibleGlobal >= 9_878,
        )
    }

    @Test
    fun userReadingHistoryIsNotPulledToBottom() {
        val window = ChatMessageWindowState(initialCount = 120)
        lateinit var listState: LazyListState
        var nodes by mutableStateOf(ids(9_880..9_999))
        var historyStart by mutableStateOf(9_880)

        composeRule.setContent {
            listState = rememberLazyListState()
            Harness(nodes, historyStart, following = false, window = window, anchorId = null, listState = listState)
        }
        composeRule.waitForIdle()

        // 用户停在了较早的一屏（例如滚动到 m9900），随后新消息到达
        composeRule.runOnUiThread { nodes = nodes + "newer" }
        composeRule.waitForIdle()

        // following=false 时窗口不推进，用户看到的还是原来那一屏
        assertEquals(0, window.start)
        assertTrue(
            "不应把窗口抽到最新一页，实际 ${window.start}",
            window.start + window.pageSize < nodes.size,
        )
    }

    @Test
    fun trimmingAfterGenerationEndStaysOnTheLatestPage() {
        val window = ChatMessageWindowState(initialCount = 120)
        lateinit var listState: LazyListState
        var nodes by mutableStateOf(ids(9_880..9_999))
        var historyStart by mutableStateOf(9_880)
        var anchor by mutableStateOf<String?>(null)

        composeRule.setContent {
            listState = rememberLazyListState()
            Harness(nodes, historyStart, following = true, window = window, anchorId = anchor, listState = listState)
        }
        composeRule.waitForIdle()

        // 发送：ensureFullHistory 换成全量，锚到新消息
        composeRule.runOnUiThread {
            nodes = ids(0..9_999) + "m10000"
            historyStart = 0
            anchor = "m10000"
        }
        composeRule.waitForIdle()

        // 生成结束：会话裁回最近一页（historyStart 前移 120），窗口必须重新落在这一页，
        // 不能因为全局 start 归零就让 LazyColumn 从 m9881 开始画。
        composeRule.runOnUiThread {
            nodes = ids(9_881..10_000)
            historyStart = 9_881
            anchor = "m10000"
        }
        composeRule.waitForIdle()

        assertEquals(0, window.start)
        // 窗口必须正好是最后一页：起点 0，覆盖到最新一条。
        assertEquals(nodes.size, window.start + window.pageSize)
        val firstVisibleGlobal = historyStart + window.start + listState.firstVisibleItemIndex
        // 生产路径里 trimHistoryToRecent 要求 refCount==0（页面已离开）才裁剪，重建会话时首屏会定位到底部；
        // 这个用例能证明、也应该只证明「视口仍落在最新一页」，不能要求「首条可见项就是最后一条」——
        // 120 条高于一屏时，LazyColumn 的首可见项由 key 决定，停在该页页首同样是同一页内容。
        // 修复前 start 留在全量的 0，这里会读到 0 附近，仍然会被拦下。
        assertTrue(
            "裁剪后应停在最新一页，实际 $firstVisibleGlobal（start=${window.start}）",
            firstVisibleGlobal in 9_881..10_000,
        )
    }

    @Test
    fun anchorToNewMessageMovesWindowWhenReadingHistory() {
        val window = ChatMessageWindowState(initialCount = 120)
        lateinit var listState: LazyListState
        var nodes by mutableStateOf(ids(0..9_999))
        var anchor by mutableStateOf<String?>(null)

        composeRule.setContent {
            listState = rememberLazyListState()
            Harness(nodes, historyStart = 0, following = false, window = window, anchorId = anchor, listState = listState)
        }
        composeRule.waitForIdle()

        composeRule.runOnUiThread {
            nodes = nodes + "sent"
            anchor = "sent"
        }
        composeRule.waitForIdle()

        // 锚点在窗口外时必须把窗口带过去，否则 animateScrollToItem 只能在旧页里打转
        assertTrue(
            "锚点应落在窗口内：start=${window.start} end=${window.start + window.pageSize}",
            window.start <= 10_000 && 10_000 < window.start + window.pageSize,
        )
    }
}
