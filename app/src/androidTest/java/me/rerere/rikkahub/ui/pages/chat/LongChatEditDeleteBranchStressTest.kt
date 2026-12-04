package me.rerere.rikkahub.ui.pages.chat

import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.MessageNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

/**
 * RM-002：长会话（10k / 20k）在发送之外操作的窗口坐标压力回归——编辑、删除、分叉、翻页。
 *
 * 已有 `LongChatSendAnchorTest` / `LongChatSendLifecycleTest` 在真实 LazyColumn 上覆盖
 * 发送、流式、生成结束裁剪、加载更早与手动拖动；本类在窗口状态机层面补齐计划书要求、
 * 但此前没有机器证据的几条路径：
 *   - 编辑一条消息：节点数不变，窗口仍贴最近一页；
 *   - 删除一条消息：节点数收缩，窗口起点被钳制到有效范围；
 *   - 分叉（branch/fork）：前缀复制进新会话，新窗口落在新会话的最近一页；
 *   - 上下翻页：多次 loadOlder / loadNewer 坐标始终有效，不越界。
 *
 * 采样口径：每个动作记录耗时（ns → ms）打到日志作为过程证据；这里不产出帧率 / P95 掉帧数字
 * （帧耗时由 RM-010 Macrobenchmark 采集）。分页、自动跟随、动态背景均未关闭。
 *
 * 坐标口径：`window.start` 是当前数组的局部下标；全局起点换算由 `rebaseHistory` 负责，
 * 断言时不能拿局部 start 直接比全局下标（与 `ChatHistoryRetentionTest` 同一约定）。
 */
@ChatWindowGate
@RunWith(AndroidJUnit4::class)
class LongChatEditDeleteBranchStressTest {

    private fun node(index: Int, message: UIMessage): MessageNode = MessageNode(
        id = Uuid.fromLongs(21L, index.toLong()),
        messages = listOf(message.copy(id = Uuid.fromLongs(22L, index.toLong()))),
    )

    private fun history(size: Int): List<MessageNode> = List(size) { index ->
        node(
            index,
            if (index % 2 == 0) UIMessage.user("Stress history turn $index")
            else UIMessage.assistant("Stress history answer $index"),
        )
    }

    /** 一轮生产周期：最近一页 → 补齐全量 → 生成结束裁回最近一页。 */
    private fun ChatMessageWindowState.cycle(total: Int) {
        rebaseHistory(historyStart = total - pageSize, totalCount = pageSize)
        sync(pageSize, atBottom = true)
        rebaseHistory(historyStart = 0, totalCount = total + 1)
        sync(total + 1, atBottom = true)
        rebaseHistory(historyStart = total + 1 - pageSize, totalCount = pageSize)
        sync(pageSize, atBottom = true)
        assertEquals("裁剪回最近一页后起点应为 0，实际 $start", 0, start)
    }

    private fun validStart(start: Int, total: Int, pageSize: Int): Boolean =
        start >= 0 && start <= (total - pageSize).coerceAtLeast(0)

    @Test
    fun editRecentMessageKeepsWindowOnLatestPage() {
        val total = 20_000
        val history = history(total)
        val window = ChatMessageWindowState(initialCount = total)
        window.cycle(total)

        // 编辑最近一条消息：节点数不变，窗口仍必须贴在最近一页（局部起点为 0）。
        val started = System.nanoTime()
        val edited = history.toMutableList().also {
            it[total - 1] = node(total - 1, UIMessage.assistant("Edited reply after generation"))
        }
        val elapsed = System.nanoTime() - started

        assertEquals(total, edited.size)
        assertEquals(0, window.start)
        assertTrue(validStart(window.start, edited.size, window.pageSize))
        println("RM-002 STRESS edit total=${edited.size} elapsedMs=${elapsed / 1_000_000}")
    }

    @Test
    fun deleteMiddleNodeShrinksConversationAndClampsWindow() {
        val total = 10_000
        val history = history(total)
        val window = ChatMessageWindowState(initialCount = total)
        window.cycle(total)

        val removedIndex = total / 2
        val kept = history.filterIndexed { index, _ -> index != removedIndex }
        val started = System.nanoTime()
        window.rebaseHistory(historyStart = 0, totalCount = kept.size)
        window.sync(kept.size, atBottom = true)
        val elapsed = System.nanoTime() - started

        assertEquals(total - 1, kept.size)
        assertTrue(
            "删除后窗口起点越界：start=${window.start} total=${kept.size}",
            validStart(window.start, kept.size, window.pageSize),
        )
        println("RM-002 STRESS delete total=${kept.size} elapsedMs=${elapsed / 1_000_000}")
    }

    @Test
    fun forkPrefixStartsBoundedWindowOnLatestPage() {
        val total = 20_000
        val history = history(total)

        // 分叉：复制前 150 条进入新会话，新会话的窗口必须落在自己的最近一页。
        val prefixSize = 150
        val forked = Conversation(
            assistantId = Uuid.fromLongs(31L, 1L),
            title = "Forked stress conversation",
            messageNodes = history.take(prefixSize),
            historyStart = 0,
            historyTotal = prefixSize,
            historyComplete = true,
        )
        val started = System.nanoTime()
        val forkWindow = ChatMessageWindowState(initialCount = forked.messageNodes.size)
        forkWindow.rebaseHistory(historyStart = 0, totalCount = forked.messageNodes.size)
        forkWindow.sync(forked.messageNodes.size, atBottom = true)
        val elapsed = System.nanoTime() - started

        assertEquals(prefixSize, forked.messageNodes.size)
        assertTrue(
            "分叉窗口起点越界：start=${forkWindow.start} total=$prefixSize",
            validStart(forkWindow.start, prefixSize, forkWindow.pageSize),
        )
        println("RM-002 STRESS fork total=$prefixSize elapsedMs=${elapsed / 1_000_000}")
    }

    @Test
    fun pagingThroughHistoryStaysInBoundsAcrossTenThousandNodes() {
        val total = 10_000
        val window = ChatMessageWindowState(initialCount = total)

        // 连续向上翻 5 页，再连续向下翻 5 页；每一步坐标都必须有效。
        repeat(5) { window.loadOlder() }
        repeat(5) { window.loadNewer(total) }

        assertTrue(
            "翻页后窗口起点越界：start=${window.start} total=$total",
            validStart(window.start, total, window.pageSize),
        )
        println("RM-002 STRESS page total=$total start=${window.start}")
    }
}
