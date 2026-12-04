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
 * 采样与判定口径（RM-006 收敛改造后）：
 * - 每轮采样前 GC 三轮、取三次读数里 totalPss 居中的那一条（`PerfMemoryEvidence.sample`）；
 * - 稳定态从第 3 轮开始；**末 4 轮每轮增量 < 2MB 且末轮 ≤ 第 3 轮 + 20MB**，不放宽；
 * - 另判 Java 存活堆：真泄漏时它先涨，allocator/缓存水位上涨时它是平的；
 * - 每条序列打成 RM006_PERF logcat，由 scripts/ci/collect_perf_evidence.py 还原成 artifact 里的 CSV，
 *   断言消息里也带整条序列与增量序列。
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

    /**
     * 窗口状态机的反复开合：万条会话进页面 → 6 次发送 → 换一份全量数组。
     *
     * 全量数组**只建一份**：旧版每轮重建两份 20,000 条字符串（≈8MB/轮），把测试自己的
     * 分配水位算进了被测序列，于是「末四轮仍在涨」其实是这个用例在涨，不是应用在涨。
     * 状态机本身只存下标（见 `ChatMessageWindowState`），它是否还抓住数组，由 Java 存活堆判定。
     *
     * 两遍同样的序列连着跑：第二遍必须停在第一遍的同一平台上，这是「缓存预热稳定值」与
     * 「无界增长」的分界证据。
     */
    @Test
    fun repeatedLongConversationCyclesDoNotGrowPss() {
        val total = 20_000
        // 案例夹具：整段测试只分配一次，之后不再参与每轮采样
        val fullHistory = nodes(total)
        assertEquals(total, fullHistory.size)

        fun pass(prefix: String): List<HeapRound> {
            val rounds = ArrayList<HeapRound>(12)
            var window: ChatMessageWindowState? = null
            repeat(12) { round ->
                window = ChatMessageWindowState(initialCount = total)
                repeat(6) { step -> window!!.sendCycle(total + round * 6 + step) }
                // 上一轮的窗口态在这里被替换掉；如果状态机把数组留在某处，存活堆会一轮一轮往上叠
                window = null
                rounds += PerfMemoryEvidence.sample(round)
            }
            PerfMemoryEvidence.publish(prefix, rounds, mapOf("nodes" to total.toString()))
            return rounds
        }

        val first = pass("state-machine-pass1")
        val second = pass("state-machine-pass2")

        PerfMemoryEvidence.assertConverges("窗口状态机第 1 遍 12 轮", first)
        PerfMemoryEvidence.assertJavaHeapFlat("窗口状态机第 1 遍 12 轮", first)
        PerfMemoryEvidence.assertConverges("窗口状态机第 2 遍 12 轮", second)
        PerfMemoryEvidence.assertJavaHeapFlat("窗口状态机第 2 遍 12 轮", second)
        assertTrue(
            "同序列重跑后平台上移了 ${second.last().totalPssKb - first.last().totalPssKb}KB：" +
                "第一遍末轮 ${first.last().totalPssKb}KB、第二遍末轮 ${second.last().totalPssKb}KB，" +
                "说明稳定态之后仍在无界增长（而不是预热到固定水位）",
            second.last().totalPssKb - first.last().totalPssKb < PerfMemoryEvidence.MAX_ROUND_DELTA_KB,
        )
        // 采样本身要有意义：每轮至少有几十 MB 的进程内存被统计到
        assertTrue("PSS 采样异常：${first.last().totalPssKb}KB", first.last().totalPssKb > 20_000)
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

    @Test
    fun trimmedSessionsReleaseTheirNodesAcrossRounds() = runBlocking {
        val total = 20_000
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val rounds = ArrayList<HeapRound>(12)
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
                rounds += PerfMemoryEvidence.sample(round)
            }

            PerfMemoryEvidence.publish(
                "session-rounds",
                rounds,
                mapOf("nodes" to total.toString(), "kept" to "120"),
            )
            PerfMemoryEvidence.assertConverges("ConversationSession 12 轮补全/裁剪", rounds)
            PerfMemoryEvidence.assertJavaHeapFlat("ConversationSession 12 轮补全/裁剪", rounds)
        } finally {
            scope.cancel()
        }
    }

    /**
     * 稳定态之后主动 trim 一次：存活堆不升、PSS 不回涨，说明「剩下的」不是应用缓存，
     * 而是 ART/allocator 已经拿到的水位。
     *
     * 这条用例是「缓存预热稳定值 vs 对象泄漏」的直接证据：trim 之前到平台、trim 之后不回退
     * 也**不继续上涨**，即没有可回收的持有者；如果 trim 之后还接着涨，那就是真持有链。
     */
    @Test
    fun trimmingCachesAfterThePlateauDoesNotKeepGrowing() = runBlocking {
        val total = 20_000
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val rounds = ArrayList<HeapRound>(8)
            repeat(6) { round ->
                val id = Uuid.random()
                val full = attachedConversation(id, total)
                val session = ConversationSession(id, full, scope, InMemoryStore(full), {})
                session.initialize(load = { full })
                session.attachmentReferenceSnapshot()
                session.trimHistoryToRecent(keep = 120)
                session.cleanup()
                rounds += PerfMemoryEvidence.sample(round)
            }
            val plateau = rounds.last()
            PerfMemoryEvidence.trimProcessCaches()
            val afterTrim = PerfMemoryEvidence.sample(rounds.size)
            rounds += afterTrim
            repeat(2) { round ->
                // trim 之后再空转两轮：没有新的会话负载，序列不该继续往上爬
                rounds += PerfMemoryEvidence.sample(rounds.size)
            }

            PerfMemoryEvidence.publish(
                "trim-probe",
                rounds,
                mapOf(
                    "plateau_total_pss_kb" to plateau.totalPssKb.toString(),
                    "plateau_java_live_kb" to plateau.javaLiveKb.toString(),
                    "after_trim_total_pss_kb" to afterTrim.totalPssKb.toString(),
                    "after_trim_java_live_kb" to afterTrim.javaLiveKb.toString(),
                ),
            )

            assertTrue(
                "trim 之后存活堆从 ${plateau.javaLiveKb}KB 涨到 ${afterTrim.javaLiveKb}KB：" +
                    "稳定态里仍有被应用抓住的对象，trim 都放不掉",
                afterTrim.javaLiveKb <= plateau.javaLiveKb + PerfMemoryEvidence.MAX_ROUND_DELTA_KB,
            )
            assertTrue(
                "trim 之后再空转，PSS 从 ${afterTrim.totalPssKb}KB 涨到 ${rounds.last().totalPssKb}KB：" +
                    "序列没有停在平台，说明不是预热水位",
                rounds.last().totalPssKb - afterTrim.totalPssKb < PerfMemoryEvidence.MAX_ROUND_DELTA_KB,
            )
            assertTrue("PSS 采样异常：${rounds.last().totalPssKb}KB", rounds.last().totalPssKb > 20_000)
            assertTrue("PSS 采样异常：${pssKb()}KB", pssKb() > 20_000)
        } finally {
            scope.cancel()
        }
    }
}
