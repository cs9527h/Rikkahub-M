package me.rerere.rikkahub.perf

import me.rerere.rikkahub.ui.pages.chat.ChatMessageWindowState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 长会话窗口的性能契约（JVM 层，CI `:app:testGithubDebugUnitTest` 可直接跑）。
 *
 * 这里不依赖 Compose 测量工具，只锁住两条和滚动/重组成本直接相关的不变量：
 * 1. 无论会话多长（1 万 / 2 万节点），每帧交给 LazyColumn 的窗口条目数恒定，
 *    不会随全量历史线性增长；
 * 2. 窗口状态推进 / 坐标换算 / 锚点落位必须是 O(1) 整型运算，实测中位耗时
 *    落在宽松但真实的上界内，防止后续改动把全量列表拷贝或线性扫描重新塞回热路径。
 *
 * 阈值只做回归兜底（环境波动下不追求绝对精度），真实帧耗时由 androidTest
 * `LongChatScrollPerfTest` 在模拟器上按同一口径采集；两组数字都进 2.4.0 性能报告。
 */
class ChatWindowPerfContractTest {

    @Test
    fun `window stays bounded for ten and twenty thousand nodes`() {
        for (total in listOf(10_000, 20_000)) {
            val window = ChatMessageWindowState(initialCount = total)
            val coords = window.coordinates(total)
            assertTrue("窗口起点越界: total=$total start=${coords.start}", coords.start in 0..total)
            assertTrue("窗口终点越界: total=$total end=${coords.endExclusive}", coords.endExclusive in 0..total)
            val visible = coords.endExclusive - coords.start
            assertTrue(
                "窗口条目数超出页大小: total=$total visible=$visible",
                visible <= ChatMessageWindowState.DEFAULT_PAGE_SIZE,
            )

            // 跟随流式追加：窗口始终贴住最新一页，绝不让 Key 表长到全量。
            repeat(50) { step ->
                window.sync(total + step, atBottom = true)
                val growing = window.coordinates(total + step)
                assertEquals(growing.start + (growing.endExclusive - growing.start), total + step)
                assertTrue(
                    "流式追加后窗口超出页大小: step=$step",
                    growing.endExclusive - growing.start <= ChatMessageWindowState.DEFAULT_PAGE_SIZE,
                )
            }
        }
    }

    @Test
    fun `history paging keeps window within bounds`() {
        val total = 10_000
        val window = ChatMessageWindowState(initialCount = total)

        // 逐页向更早历史翻，起点单调回退但永不越界；每页可见条目恒定。
        repeat(total / ChatMessageWindowState.DEFAULT_PAGE_SIZE) {
            val before = window.start
            window.loadOlder()
            val coords = window.coordinates(total)
            assertTrue("loadOlder 后起点回退异常: $before -> ${coords.start}", coords.start <= before)
            assertTrue(
                "loadOlder 后窗口越界: start=${coords.start} end=${coords.endExclusive}",
                coords.endExclusive in 0..total && coords.start in 0..total,
            )
            if (window.start == 0) return@repeat
        }

        // 逐页向新翻，同样夹在边界内。
        repeat(total / ChatMessageWindowState.DEFAULT_PAGE_SIZE) {
            window.loadNewer(total)
            val coords = window.coordinates(total)
            assertTrue(
                "loadNewer 后窗口越界: start=${coords.start} end=${coords.endExclusive}",
                coords.endExclusive in 0..total && coords.start in 0..total,
            )
        }
    }

    @Test
    fun `hot window operations stay O(1) under conservative budget`() {
        val total = 20_000
        val window = ChatMessageWindowState(initialCount = total)

        // 预热：吃掉 JIT / 类加载噪声。
        repeat(50) {
            window.sync(total, atBottom = true)
            window.coordinates(total)
            window.localIndex(total - 1)
            window.ensureVisible(total - 1, total)
        }

        val samples = mutableListOf<Long>()
        repeat(MEASURE_ITERATIONS) {
            val startNs = System.nanoTime()
            window.sync(total, atBottom = true)
            val coords = window.coordinates(total)
            window.localIndex(total - 1)
            window.ensureVisible(total - 1, total)
            samples.add(System.nanoTime() - startNs)
        }

        samples.sort()
        val medianNs = samples[samples.size / 2]
        val p95Index = (samples.size * 0.95).toInt().coerceIn(0, samples.size - 1)
        val p95Ns = samples[p95Index]
        println("WINDOW_PERF total=$total iterations=$MEASURE_ITERATIONS median=${medianNs}ns p95=${p95Ns}ns")

        // 单次「推进 + 坐标换算 + 锚点落位」整段是整型运算；上界 200µs 留足 CI 抖动余量，
        // 超过即说明热路径被塞回了线性拷贝/扫描。
        assertTrue("窗口热路径中位耗时超预算: ${medianNs}ns", medianNs <= BUDGET_MEDIAN_NS)
        assertTrue("窗口热路径 p95 耗时超预算: ${p95Ns}ns", p95Ns <= BUDGET_P95_NS)
    }

    private companion object {
        const val MEASURE_ITERATIONS = 300
        const val BUDGET_MEDIAN_NS = 200_000L
        const val BUDGET_P95_NS = 1_000_000L
    }
}
