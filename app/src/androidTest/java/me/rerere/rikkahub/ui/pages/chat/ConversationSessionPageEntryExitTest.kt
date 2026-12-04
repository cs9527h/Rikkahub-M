package me.rerere.rikkahub.ui.pages.chat

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.service.ConversationSession
import me.rerere.rikkahub.service.ConversationSessionManager
import me.rerere.rikkahub.service.ConversationStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.ref.WeakReference
import kotlin.uuid.Uuid

/**
 * RM-064：反复进出会话页之后，会话对象必须真的从注册表里消失，而不是「页面走了、全量历史还在」。
 *
 * 覆盖的是页面进出真正调用的那条链：`ChatPage` → `ChatVM.init` → `ChatService.addConversationReference`
 * → `ConversationSessionManager.acquire`；离开则是 `ChatVM.onCleared` → `removeConversationReference`
 * → `release`，之后由 5 秒空闲检查触发 `removeIfIdle` → `cleanup()`。这里直接驱动同一个管理器的
 * acquire/release/removeIfIdle，不经过 Koin 与真实数据库（那需要完整应用环境）。
 *
 * 每轮断言三件事：
 * 1. 进入后拿到全量历史（[ConversationSession.retainedNodeCount] = 20,000）；
 * 2. 离开后状态与附件引用缓存同时落到窗口大小（120 / 0），注册表里也不再有这个会话；
 * 3. 全部轮次结束后，退出过的会话对象必须被 GC 回收——说明注册表、目录缓存、事件流都没有
 *    在会话之外继续抓着它。PSS / 存活堆序列同样落进 artifact（见 [PerfMemoryEvidence]）。
 *
 * 仍然覆盖不到的：真实 ChatPage + ChatVM 的路由往返（需要 Koin/数据库注入），以及真机长时驻留。
 */
@ChatWindowGate
@RunWith(AndroidJUnit4::class)
class ConversationSessionPageEntryExitTest {

    /** 测试用的会话存储：只留在内存里，不落库 */
    private class InMemoryStore : ConversationStore {
        @Volatile
        var persisted: Conversation? = null

        override suspend fun prepareWrite(): (Conversation) -> Conversation = { it }

        override suspend fun write(previous: Conversation?, current: Conversation) {
            persisted = current
        }
    }

    private fun conversation(id: Uuid, total: Int): Conversation =
        Conversation.ofId(id).updateCurrentMessages(
            (0 until total).map { index ->
                UIMessage.user("m$index:" + "y".repeat(200))
                    .copy(parts = listOf(UIMessagePart.Image("file:///tmp/rm064-$id-$index.png")))
            }
        )

    /**
     * 等退出后的会话对象被真正回收。
     *
     * 注册表已经移除它们，但 `release()` 排的空闲检查是 `scope.launch` 出去的：`cleanup()` 取消之后，
     * 那个（已取消的）任务还要等调度器把它跑完才会松开最后一个引用。给一个有界窗口（默认 3s，
     * 远大于排空所需，又小于 5s 的空闲阈值，所以真有一条活着的空闲任务时照样红），期间反复 GC；
     * 窗口结束仍有存活才判为真持有。
     */
    private fun awaitCollected(
        references: List<Pair<Int, WeakReference<ConversationSession>>>,
        timeoutMs: Long = 3_000,
    ): Int {
        val deadline = System.currentTimeMillis() + timeoutMs
        var alive = references.count { it.second.get() != null }
        while (alive > 0 && System.currentTimeMillis() < deadline) {
            System.gc()
            Thread.sleep(100)
            alive = references.count { it.second.get() != null }
        }
        return alive
    }


    /**
     * 一轮进出：进入（acquire + 补齐全量）→ 取附件引用快照 → 离开（release + 回收）。
     *
     * **必须放在独立方法里**：`repeat` 是 inline，循环体会内联进调用者；ART 的栈图会把
     * 引用类型的局部变量标成「到方法结束都存活」，于是最后一轮的会话被正在执行的栈帧抓着，
     * WeakReference 永远清不掉（实测就是这么红的：只有最后一轮剩下，registry/scope 都空）。
     * 放进独立方法后，方法一返回，那一帧连同局部变量一起没了。
     */
    private fun enterAndLeavePage(
        manager: ConversationSessionManager,
        id: Uuid,
        total: Int,
        keep: Int,
        round: Int,
    ): WeakReference<ConversationSession> {
        val full = conversation(id, total)
        // 页面进入：ChatVM.init → ChatService.addConversationReference
        val session = manager.acquire(id)
        runBlocking { session.initialize(load = { full }) }
        session.attachmentReferenceSnapshot()
        assertEquals("第 $round 轮进入页面后应拿到全量历史", total, session.retainedNodeCount)

        // 页面离开：ChatVM.onCleared → removeConversationReference，随后空闲检查回收
        manager.release(id)
        assertEquals("第 $round 轮离开页面时必须裁回最近一页", keep, session.retainedNodeCount)
        assertEquals("第 $round 轮离开页面后附件引用缓存必须放掉", 0, session.retainedAttachmentCacheCount)
        manager.removeIfIdle(session)
        assertNull("第 $round 轮离开页面后会话必须从注册表移除", manager.get(id))
        return WeakReference(session)
    }

    @Test
    fun enteringAndLeavingThePageReleasesTheSession() {
        val total = 20_000
        val keep = 120
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val id = Uuid.random()
        val manager = ConversationSessionManager(
            scope = scope,
            store = InMemoryStore(),
            createInitialConversation = { Conversation.ofId(it) },
            onGenerationFinished = { _, _ -> },
        )
        // 记住轮次：断言失败时要能说出「剩的是哪一轮」
        val references = ArrayList<Pair<Int, WeakReference<ConversationSession>>>(8)
        val rounds = ArrayList<HeapRound>(8)
        try {
            repeat(8) { round ->
                references += round to enterAndLeavePage(manager, id, total, keep, round)
                rounds += PerfMemoryEvidence.sample(round)
            }

            val alive = awaitCollected(references)
            val survivors = references.filter { it.second.get() != null }.map { it.first }
            // 红了要说清楚「剩的是谁、它还拿着多少东西、注册表里有没有、scope 里有没有活任务」
            val detail = survivors.joinToString("; ") { round ->
                val session = references.first { it.first == round }.second.get()
                "round=$round id=${session?.id} initialized=${session?.isInitialized} " +
                    "inUse=${session?.isInUse} nodes=${session?.retainedNodeCount} " +
                    "cached=${session?.retainedAttachmentCacheCount}"
            }
            Log.i(
                "RM006_PERF",
                "page-entry-exit survivors=$survivors alive=$alive registry=${manager.snapshot().size} " +
                    "scopeChildren=${scope.coroutineContext[Job]?.children?.count()} $detail",
            )
            PerfMemoryEvidence.publish(
                "page-entry-exit",
                rounds,
                mapOf(
                    "rounds" to "8",
                    "nodes" to total.toString(),
                    "alive_sessions" to alive.toString(),
                    "survivor_rounds" to survivors.toString(),
                    "survivor_detail" to survivors.joinToString("|") { it.toString() },
                ),
            )
            assertEquals("退出页面后仍有 $alive 个会话对象被持有（注册表/缓存/事件流里有持有链）", 0, alive)
            PerfMemoryEvidence.assertConverges("会话页反复进出 8 轮", rounds)
            PerfMemoryEvidence.assertJavaHeapFlat("会话页反复进出 8 轮", rounds)
        } finally {
            manager.cleanup()
            scope.cancel()
        }
    }
}
