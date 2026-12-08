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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.rerere.rikkahub.perf.PerfBenchmarkSupport
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 2.4.0 性能专项：长会话（1 万节点）窗口化列表的组合 / 滚动回归。
 *
 * 与 [ChatWindowScrollRegressionTest] 同一套真实 LazyColumn + [ChatMessageWindowState]
 * 管线，只补性能口径：
 * - 首帧组合到 idle 的耗时；
 * - 连续上翻每轮到 idle 的耗时样本；
 * - 断言窗口条目数恒定（不随全量历史增长），LazyColumn 实际可见项不超出页大小。
 *
 * 数字走 `LONG_CHAT_UI_PERF` 日志，供 2.4.0 性能报告做前后对比；模拟器共享宿主、
 * 软件渲染，绝对帧耗时只作趋势参考，真机帧稳定性仍需设备验收。
 */
@ChatWindowGate
@RunWith(AndroidJUnit4::class)
class LongChatScrollPerfTest {

    @get:Rule
    val compose = createComposeRule()

    private fun ids(total: Int): List<String> = List(total) { "m$it" }

    @Test
    fun `ten thousand node list composes and scrolls within bounded window`() {
        val total = 10_000
        val nodes = ids(total)
        val window = ChatMessageWindowState(initialCount = total)
        lateinit var listState: LazyListState

        val firstCompositionNs: Long
        val scrollSamples = mutableListOf<Long>()

        val content = @Composable {
            listState = rememberLazyListState()
            window.rebaseHistory(0, nodes.size)
            LaunchedEffect(nodes.size) { window.sync(nodes.size, atBottom = true) }
            val coords = window.coordinates(nodes.size)
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("messages"),
            ) {
                itemsIndexed(
                    nodes.subList(coords.start, coords.endExclusive),
                    key = { _, id -> id },
                ) { _, id ->
                    Text(text = id, modifier = Modifier.fillMaxWidth().height(40.dp))
                }
            }
        }

        val t0 = System.nanoTime()
        compose.setContent(content)
        compose.waitForIdle()
        firstCompositionNs = System.nanoTime() - t0

        repeat(SCROLL_ROUNDS) {
            val roundStart = System.nanoTime()
            compose.onNodeWithTag("messages").performTouchInput { swipeUp() }
            compose.waitForIdle()
            scrollSamples.add(System.nanoTime() - roundStart)
        }

        val coords = window.coordinates(total)
        val visible = coords.endExclusive - coords.start
        assertTrue(
            "窗口条目数超出页大小: visible=$visible",
            visible <= ChatMessageWindowState.DEFAULT_PAGE_SIZE,
        )
        val lazyVisible = listState.layoutInfo.visibleItemsInfo.size
        assertTrue(
            "LazyColumn 可见项超出窗口: visible=$lazyVisible",
            lazyVisible <= ChatMessageWindowState.DEFAULT_PAGE_SIZE + 2,
        )
        assertTrue("窗口起点越界: start=${coords.start}", coords.start in 0..total)

        PerfBenchmarkSupport.record(
            "first-composition",
            listOf(firstCompositionNs),
            mapOf("nodes" to total.toString()),
            marker = PerfBenchmarkSupport.UI_MARKER,
        )
        PerfBenchmarkSupport.record(
            "scroll-idle",
            scrollSamples,
            mapOf("nodes" to total.toString(), "rounds" to SCROLL_ROUNDS.toString()),
            marker = PerfBenchmarkSupport.UI_MARKER,
        )
    }

    private companion object {
        const val SCROLL_ROUNDS = 8
    }
}
