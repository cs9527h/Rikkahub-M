package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-002 全生命周期回归：一次完整回合里窗口要在「最近一页 ↔ 全量历史 ↔ 最近一页」之间来回换坐标。
 *
 * 之前的用例分别验证了「换全量」和「裁回一页」，但生产路径是连着发生的：进入长会话（一页）
 * → 发送（全量 + 新用户消息）→ 流式追加 → 生成结束裁回一页 → 再次发送。任何一步把局部下标
 * 当成全局下标，都会让列表跳到最早的历史页，再在裁剪时跳回底部。这里按生产顺序在纯 JVM 上
 * 逐步断言窗口始终非空且贴着最新一页。
 */
class ChatMessageWindowLifecycleTest {
    private val pageSize = ChatMessageWindowState.DEFAULT_PAGE_SIZE

    private fun ChatMessageWindowState.assertWindowCoversLatest(totalCount: Int) {
        assertTrue("start 不能为负：$start", start >= 0)
        assertTrue(
            "窗口不能越过数组末尾：start=$start total=$totalCount",
            start <= (totalCount - pageSize).coerceAtLeast(0),
        )
        assertEquals(
            "跟随态下窗口右边界必须贴住最后一条：start=$start total=$totalCount",
            totalCount,
            start + pageSize,
        )
    }

    @Test
    fun `whole turn keeps the latest page and never renders an empty window`() {
        // 1. 进入万条会话：内存里只有最近一页，historyStart=9880
        val window = ChatMessageWindowState(initialCount = pageSize)
        window.rebaseHistory(historyStart = 9_880, totalCount = pageSize)
        assertEquals(0, window.start)

        // 2. 发送：ensureFullHistory 换成全量（+1 条新用户消息），historyStart 回到 0
        window.rebaseHistory(historyStart = 0, totalCount = 10_001)
        window.sync(10_001, atBottom = true)
        window.assertWindowCoversLatest(10_001)

        // 3. 流式追加：节点数持续增长，窗口跟着推进
        for (total in 10_002..10_006) {
            window.sync(total, atBottom = true)
            window.assertWindowCoversLatest(total)
        }

        // 4. 生成结束：内存裁回最近一页，historyStart 跟着变成 9886
        window.rebaseHistory(historyStart = 9_886, totalCount = pageSize)
        assertEquals(0, window.start)
        assertEquals(pageSize, window.start + pageSize)

        // 5. 再次发送：又换回全量，仍停在最新一页
        window.rebaseHistory(historyStart = 0, totalCount = 10_007)
        window.sync(10_007, atBottom = true)
        window.assertWindowCoversLatest(10_007)
    }

    @Test
    fun `anchoring a new message after a trim moves the window forward`() {
        val window = ChatMessageWindowState(initialCount = pageSize)
        window.rebaseHistory(historyStart = 9_880, totalCount = pageSize)
        window.rebaseHistory(historyStart = 0, totalCount = 10_006)
        window.sync(10_006, atBottom = true)

        // 裁剪回一页后用户在历史里，发送的新消息落在窗口之外：换回全量后锚点必须把窗口带过去
        window.rebaseHistory(historyStart = 9_886, totalCount = pageSize)
        window.rebaseHistory(historyStart = 0, totalCount = 10_007)
        val total = 10_007
        val local = window.ensureVisible(total - 1, total)
        assertTrue("锚点应落在窗口内：local=$local start=${window.start}", local in 1..pageSize)
        assertEquals(total - 1, window.start + local - window.topOffset)
    }

    @Test
    fun `a shrunken array with unchanged historyStart cannot leave the window out of range`() {
        // 全量在内存里（historyStart=0，10,000 条），窗口贴着底部
        val window = ChatMessageWindowState(initialCount = 10_000)
        window.rebaseHistory(historyStart = 0, totalCount = 10_000)
        assertEquals(9_880, window.start)

        // 某个恢复/清理路径把内存换成只剩一页，但 historyStart 仍是 0（transient 字段丢失）。
        // 修复前：早退分支保留 start=9880，ChatList 截断成 subList(120, 120)，整段会话渲染成空白。
        window.rebaseHistory(historyStart = 0, totalCount = pageSize)
        assertEquals(0, window.start)
        assertEquals(pageSize, window.start + pageSize)
    }

    @Test
    fun `four tier matrix follows streaming keeps history position and rebases after trim`() {
        // 100 / 1,000 / 10,000 / 20,000 四档规模，按生产顺序走一遍：
        // 窗口态进入 → 补齐全量跟随 → 上滑读历史不被新消息拽回 → 裁回一页 → 坐标三向换算自洽。
        for (total in listOf(100, 1_000, 10_000, 20_000)) {
            val loadedPage = pageSize.coerceAtMost(total)
            val window = ChatMessageWindowState(initialCount = loadedPage)

            // 1. 窗口态进入：只加载最近一页，起点落在数组开头。
            window.rebaseHistory(historyStart = total - loadedPage, totalCount = loadedPage)
            assertEquals(0, window.start)

            // 2. 发送补齐全量，跟随态贴住最新一页。窗口容量始终是 pageSize，不是首次加载的条数。
            window.rebaseHistory(historyStart = 0, totalCount = total + 1)
            window.sync(total + 1, atBottom = true)
            val latestStart = (total + 1 - pageSize).coerceAtLeast(0)
            assertEquals("total=$total 补齐全量后应贴最新一页", latestStart, window.start)

            // 3. 用户主动上滑到历史中段；随后新消息到达，窗口不能被抽回最新一页。
            val target = total / 2
            window.ensureVisible(target, total + 1)
            val readingStart = window.start
            assertTrue(
                "total=$total 翻历史后应离开最新一页",
                readingStart < latestStart || total <= pageSize,
            )
            window.sync(total + 2, atBottom = false)
            assertEquals(
                "total=$total 读历史时新消息把窗口拽回了底部",
                readingStart,
                window.start,
            )

            // 4. 生成结束裁回最近一页：窗口重新落在这一页开头。
            window.rebaseHistory(historyStart = latestStart, totalCount = total + 1)
            assertEquals(0, window.start)

            // 5. 坐标快照的 全局 ↔ 数组 ↔ 行号 三向换算自洽，且与 localIndex 一致。
            val coords = window.coordinates(total + 1)
            assertEquals(latestStart, coords.historyStart)
            val sample = loadedPage / 2
            assertEquals(sample, coords.globalToArray(coords.arrayToGlobal(sample)))
            assertEquals(window.localIndex(sample), coords.arrayToLazy(sample))
        }
    }

    @Test
    fun `window stays non-empty for any history length`() {
        for (count in listOf(1, 2, 119, 120, 121, 240, 1_000, 10_000, 20_000)) {
            val window = ChatMessageWindowState(initialCount = count)
            window.rebaseHistory(historyStart = 0, totalCount = count)
            window.sync(count, atBottom = true)
            val start = window.start.coerceAtMost(count)
            val end = (start + pageSize).coerceAtMost(count)
            assertTrue("count=$count 窗口为空：start=$start end=$end", end > start)
            assertEquals(count, end)
        }
    }
}
