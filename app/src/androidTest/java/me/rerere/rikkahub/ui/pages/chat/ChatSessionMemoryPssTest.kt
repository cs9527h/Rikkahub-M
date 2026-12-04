package me.rerere.rikkahub.ui.pages.chat

import android.os.Debug
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.service.ConversationSession
import me.rerere.rikkahub.service.ConversationStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

/**
 * RM-006 / RM-064：会话页反复开合之后进程内存不持续上涨（模拟器 PSS 采样）。
 *
 * 纯 JVM 侧的内存断言见 `app/src/test/.../ChatHistoryRetentionTest.kt`，那里只能看到
 * 堆里的对象；这里看的是设备进程的真实 PSS，能覆盖「字符串/图片/数据库游标在
 * 原生堆里留下的碎片」，也是计划书要求的「压力测试无持续增长」的机器证据。
 *
 * 采样口径：
 * - 每轮模拟一次万条会话进页面（加载最近一页 → 补齐全量 → 生成结束裁回一页），
 *   循环 6 次发送；
 * - 第 3 轮之后进入稳定态，取 `totalPss` 序列；
 * - 允许 40MB 浮动（模拟器 GC 时机与 dex 缓存都会抖），超过即判定为持续增长。
 *
 * 第二个用例走真实会话对象：`ConversationSession` 每轮补齐全量 → 取附件引用快照 →
 * 裁回一页，断言「状态里的节点数」和「附件引用缓存里的节点数」同时落到窗口大小。
 * 只看 PSS 分不清「真的还活着」和「allocator 没还给系统」，所以这里两样都测：
 * 对象所有权用确定性的计数断言，PSS 只作为不回归的粗线。
 */
@ChatWindowGate
@RunWith(AndroidJUnit4::class)
class ChatSessionMemoryPssTest {

    private fun nodes(count: Int): List<String> =
        List(count) { index -> "m$index:" + "y".repeat(200) }

    private fun ChatMessageWindowState.sendCycle(total: Int) {
        // ChatList 传的 totalCount 是当前数组长度：最近一页只有 pageSize 条
        rebaseHistory(historyStart = total - pageSize, totalCount = pageSize)
        sync(pageSize, atBottom = true)
        rebaseHistory(historyStart = 0, totalCount = total + 1)
        sync(total + 1, atBottom = true)
        rebaseHistory(historyStart = total + 1 - pageSize, totalCount = pageSize)
        sync(pageSize, atBottom = true)
        assertEquals("窗口应回到最近一页开头", 0, start)
    }

    private fun pssKb(): Long {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        return info.totalPss.toLong()
    }

    @Test
    fun repeatedLongConversationCyclesDoNotGrowPss() {
        val total = 20_000
        val samples = ArrayList<Long>(12)
        var history: List<String>? = nodes(total)

        repeat(12) { round ->
            var window = ChatMessageWindowState(initialCount = total)
            repeat(6) { step -> window.sendCycle(total + round * 6 + step) }
            window = ChatMessageWindowState(initialCount = total)
            // 上一轮的全量数组在这里被替换掉；如果不释放，PSS 会一轮一轮往上叠
            history = nodes(total)
            history = null
            Thread.sleep(120)
            System.gc()
            Thread.sleep(120)
            samples.add(pssKb())
        }

        // 把采样序列打进 CI 日志：验收要的是可复核的数字，不是一句“通过”
        println("RM-006 PSS samples (KB): " + samples.joinToString(", "))

        val warm = samples[2]
        val last = samples.last()
        val growthKb = last - warm
        assertTrue(
            "12 轮万条会话后 PSS 从 ${warm}KB 涨到 ${last}KB，持续增长 ${growthKb}KB（上限 40MB）",
            growthKb < 40L * 1024,
        )
        // 采样本身要有意义：每轮至少有几十 MB 的进程内存被统计到
        assertTrue("PSS 采样异常：${last}KB", last > 20_000)
    }

    /** 测试用的会话存储：只留在内存里，不落库 */
    private class InMemoryStore(var persisted: Conversation? = null) : ConversationStore {
        override suspend fun prepareWrite(): (Conversation) -> Conversation = { it }

        override suspend fun write(previous: Conversation?, current: Conversation) {
            persisted = current
        }
    }

    private fun attachedConversation(id: Uuid, total: Int): Conversation =
        Conversation.ofId(id).updateCurrentMessages(
            (0 until total).map { index ->
                UIMessage.user("m$index:" + "y".repeat(200))
                    .copy(parts = listOf(UIMessagePart.Image("file:///tmp/pss-$id-$index.png")))
            }
        )

    private data class PssSample(val total: Long, val dalvik: Long, val native: Long)

    private fun pssSample(): PssSample {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        return PssSample(
            total = info.totalPss.toLong(),
            dalvik = info.dalvikPss.toLong(),
            native = info.nativePss.toLong(),
        )
    }

    @Test
    fun trimmedSessionsReleaseTheirNodesAcrossRounds() = runBlocking {
        val total = 20_000
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val samples = ArrayList<PssSample>(12)
            repeat(12) { round ->
                val id = Uuid.random()
                val full = attachedConversation(id, total)
                val store = InMemoryStore(full)
                val session = ConversationSession(id, full, scope, store, {})

                // 一轮 = 进会话后补齐全量、取一次附件引用快照、生成结束裁回一页
                session.initialize(load = { full })
                assertEquals("第 $round 轮应先拿到全量历史", total, session.retainedNodeCount)
                session.attachmentReferenceSnapshot()
                assertEquals(total, session.retainedAttachmentCacheCount)
                assertTrue("第 $round 轮裁剪应当生效", session.trimHistoryToRecent(keep = 120))

                // 所有权断言：状态之外的附件引用缓存也必须放掉被裁掉的节点
                assertEquals("第 $round 轮状态应只剩一页", 120, session.retainedNodeCount)
                assertEquals("第 $round 轮附件引用缓存应放掉被裁节点", 0, session.retainedAttachmentCacheCount)

                session.cleanup()
                session.attachmentReferenceSnapshot()
                Thread.sleep(120)
                System.gc()
                Thread.sleep(120)
                samples.add(pssSample())
            }

            println(
                "RM-006 session PSS samples (KB): total=" +
                    samples.joinToString(", ") { it.total.toString() }
            )
            println(
                "RM-006 session PSS breakdown (KB): dalvik=" +
                    samples.joinToString(", ") { it.dalvik.toString() } +
                    " native=" + samples.joinToString(", ") { it.native.toString() }
            )

            val warm = samples[2].total
            val last = samples.last().total
            assertTrue(
                "12 轮万条会话补全/裁剪后 PSS 从 ${warm}KB 涨到 ${last}KB，持续增长 ${last - warm}KB（上限 40MB）",
                last - warm < 40L * 1024,
            )
        } finally {
            scope.cancel()
        }
    }
}
