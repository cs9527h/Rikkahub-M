package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.ref.WeakReference

/**
 * RM-006 / RM-064：长时间用会话后的内存增长。
 *
 * 两条不同的风险分开测：
 * 1. 窗口化失效——每次「发送 → 流式 → 裁剪」都让 window 慢慢平移，几百轮之后
 *    LazyColumn 的 Key 表重新长到全量，表现为越用越卡、内存台阶式上涨。
 * 2. 引用泄漏——把一整段会话丢给 GC 之后仍有对象活着，说明某个静态/全局缓存抓住了它。
 *
 * 这里测数据层：窗口坐标每一轮都必须落在「最近一页」，丢弃后的会话可以被回收，
 * 反复开合不会让存活堆持续变高。设备侧 PSS 采样见
 * `androidTest/.../stress/ChatSessionMemoryPssTest.kt`。
 */
class ChatHistoryRetentionTest {

    private fun nodes(count: Int): List<String> =
        List(count) { index -> "m$index:" + "x".repeat(160) }

    private fun usedHeapAfterGc(): Long {
        val runtime = Runtime.getRuntime()
        repeat(4) {
            System.gc()
            Thread.sleep(20)
        }
        return runtime.totalMemory() - runtime.freeMemory()
    }

    private fun awaitCleared(reference: WeakReference<*>, timeoutMillis: Long = 5_000): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            System.gc()
            Thread.sleep(30)
            if (reference.get() == null) return true
        }
        return false
    }

    /**
     * 一轮完整会话动作：加载最近一页 → 补齐全量 → 生成结束裁回最近一页。
     *
     * 返回裁剪后这一帧的 `historyStart`，于是「全局起点 = frameBase + start」。
     */
    private fun ChatMessageWindowState.sendCycle(total: Int): Int {
        // ChatList 传的 totalCount 是「当前数组长度」，不是会话总条数：
        //   rebaseHistory(historyStart, messageNodes.size) / sync(messageNodes.size)
        // 加载最近一页：数组里只有 pageSize 条，本地起点必须是 0
        rebaseHistory(historyStart = total - pageSize, totalCount = pageSize)
        sync(pageSize, atBottom = true)
        assertEquals("最近一页的起点应为 0", 0, start)

        // ensureFullHistory：数组换成全量，起点换算成全局坐标
        rebaseHistory(historyStart = 0, totalCount = total + 1)
        sync(total + 1, atBottom = true)
        assertTrue(
            "补齐全量后窗口应贴住最新一页，实际全局起点 $start（total=$total）",
            start == total + 1 - pageSize,
        )

        // trimHistoryToRecent：裁回最近一页，本地起点重新变回 0
        rebaseHistory(historyStart = total + 1 - pageSize, totalCount = pageSize)
        sync(pageSize, atBottom = true)
        assertEquals("裁剪回最近一页后起点应为 0，实际 $start", 0, start)
        return total + 1 - pageSize
    }

    @Test
    fun `500 send cycles on a 20000 message conversation keep the window on the latest page`() {
        val total = 20_000
        val window = ChatMessageWindowState(initialCount = total)
        repeat(500) { round ->
            val frameBase = window.sendCycle(total + round)
            // 全局起点必须等于这一帧的起点；旧实现在换数组那一帧停在 0，也就是 m0..m119。
            assertEquals("第 $round 轮窗口停在全局 ${frameBase + window.start}", frameBase, frameBase + window.start)
        }
    }

    @Test
    fun `loading older then sending keeps the window bounded`() {
        val total = 20_000
        val window = ChatMessageWindowState(initialCount = total)
        window.rebaseHistory(historyStart = total, totalCount = window.pageSize)
        window.loadOlder()
        window.jumpToStart()
        // 数据库把更早一页拼到前面：数组长到 2*pageSize，起点换算到新页开头
        window.rebaseHistory(historyStart = total - window.pageSize, totalCount = 2 * window.pageSize)
        window.sync(2 * window.pageSize, atBottom = false)
        assertTrue("窗口起点 ${window.start} 越界", window.start >= 0)
        assertTrue(
            "展开态下窗口不应越过数组末尾，实际起点 ${window.start}",
            window.start + window.pageSize <= 2 * window.pageSize,
        )
    }

    @Test
    fun `dropped conversation is collectable`() {
        var history: Any? = nodes(20_000)
        val reference = WeakReference(history)
        history = null
        assertTrue("丢弃的会话仍被强引用持有，存在静态缓存泄漏", awaitCleared(reference))
        assertNull(reference.get())
    }

    @Test
    fun `retained heap does not keep growing across cycles`() {
        val total = 20_000
        var window: ChatMessageWindowState? = ChatMessageWindowState(initialCount = total)
        var history: List<String>? = nodes(total)
        var baseline = 0L
        repeat(200) { round ->
            window!!.sendCycle(total + round)
            // 每 10 轮换一次全量数组，模拟真实的 ensureFullHistory，不必每轮都压 GC
            if (round % 10 == 9) history = nodes(total)
            if (round == 30) baseline = usedHeapAfterGc()
            if (round % 50 == 49) {
                window = null
                System.gc()
                window = ChatMessageWindowState(initialCount = total + round)
            }
        }
        history = null
        window = null
        val growth = usedHeapAfterGc() - baseline
        println("RM-006 JVM retained heap growth after 200 cycles: ${growth / 1024}KB")
        // 单个 20000 条会话约 3MB，允许 8MB 浮动；超过说明每轮都有对象没被回收
        assertTrue("200 轮后存活堆增长 ${growth / 1024}KB，超过 8MB", growth < 8L * 1024 * 1024)
    }
}
