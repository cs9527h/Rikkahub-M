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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.ui.test.junit4.createComposeRule
import me.rerere.rikkahub.perf.PerfBenchmarkSupport
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/**
 * 2.4.0 性能专项：长会话滚动分段定位（诊断用）。
 *
 * 把一轮上翻拆成三段分别计时：窗口状态推进 / 手势分发 / 组合布局到 idle；
 * 同时统计每轮条目组合次数增量，判断是否存在「每帧对可见项重复组合」。
 * 数字走 [PerfBenchmarkSupport.UI_MARKER]，供定位根因；断言只守住窗口有界这一行为不变量。
 */
@ChatWindowGate
@RunWith(AndroidJUnit4::class)
class LongChatScrollSegmentPerfTest {

    @get:Rule
    val compose = createComposeRule()

    private fun ids(total: Int): List<String> = List(total) { "m$it" }

    @Test
    fun segmentedScrollBreaksDownWhereTimeGoes() {
        val total = 10_000
        val nodes = ids(total)
        val window = ChatMessageWindowState(initialCount = total)
        val composeCounter = AtomicInteger(0)
        lateinit var listState: LazyListState

        val stateSamples = mutableListOf<Long>()
        val gestureSamples = mutableListOf<Long>()
        val idleSamples = mutableListOf<Long>()
        val composeDeltas = mutableListOf<Int>()

        val content = @Composable {
            listState = rememberLazyListState()
            window.rebaseHistory(0, nodes.size)
            LaunchedEffect(nodes.size) { window.sync(nodes.size, atBottom = true) }
            val coords = window.coordinates(nodes.size)
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().testTag("messages"),
            ) {
                itemsIndexed(
                    nodes.subList(coords.start, coords.endExclusive),
                    key = { _, id -> id },
                ) { _, id ->
                    composeCounter.incrementAndGet()
                    Text(text = id, modifier = Modifier.fillMaxWidth().height(40.dp))
                }
            }
        }

        val t0 = System.nanoTime()
        compose.setContent(content)
        compose.waitForIdle()
        val firstCompositionNs = System.nanoTime() - t0
        val composeAfterFirst = composeCounter.get()

        repeat(SCROLL_ROUNDS) {
            val before = composeCounter.get()

            val s0 = System.nanoTime()
            window.sync(nodes.size, atBottom = true)
            val coords = window.coordinates(nodes.size)
            check(coords.endExclusive - coords.start <= ChatMessageWindowState.DEFAULT_PAGE_SIZE)
            stateSamples.add(System.nanoTime() - s0)

            val g0 = System.nanoTime()
            compose.onNodeWithTag("messages").performTouchInput { swipeUp() }
            gestureSamples.add(System.nanoTime() - g0)

            val i0 = System.nanoTime()
            compose.waitForIdle()
            idleSamples.add(System.nanoTime() - i0)

            composeDeltas.add(composeCounter.get() - before)
        }

        PerfBenchmarkSupport.record(
            "seg-state", stateSamples, mapOf("nodes" to total.toString()), PerfBenchmarkSupport.UI_MARKER,
        )
        PerfBenchmarkSupport.record(
            "seg-gesture", gestureSamples, mapOf("nodes" to total.toString()), PerfBenchmarkSupport.UI_MARKER,
        )
        PerfBenchmarkSupport.record(
            "seg-idle", idleSamples, mapOf("nodes" to total.toString()), PerfBenchmarkSupport.UI_MARKER,
        )
        PerfBenchmarkSupport.record(
            "first-composition", listOf(firstCompositionNs), mapOf("nodes" to total.toString()),
            PerfBenchmarkSupport.UI_MARKER,
        )
        PerfBenchmarkSupport.record(
            "compose-after-first", listOf(composeAfterFirst.toLong()),
            mapOf("rounds" to SCROLL_ROUNDS.toString()), PerfBenchmarkSupport.UI_MARKER,
        )
        composeDeltas.forEachIndexed { round, delta ->
            PerfBenchmarkSupport.record(
                "compose-delta-round$round", listOf(delta.toLong()),
                mapOf("nodes" to total.toString()), PerfBenchmarkSupport.UI_MARKER,
            )
        }
    }

    private companion object {
        const val SCROLL_ROUNDS = 8
    }
}
