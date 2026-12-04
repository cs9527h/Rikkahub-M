package me.rerere.rikkahub.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.ref.WeakReference
import kotlin.uuid.Uuid

class ConversationSessionManagerTest {
    private class Rig {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val completions = mutableListOf<ConversationSession>()
        val manager = ConversationSessionManager(
            scope = scope,
            store = FakeConversationStore(),
            createInitialConversation = { Conversation.ofId(it) },
            onGenerationFinished = { session, _ -> completions.add(session) },
        )

        fun close() {
            manager.cleanup()
            scope.cancel()
        }
    }

    @Test
    fun `same conversation shares a session while different conversations stay isolated`() {
        val rig = Rig()
        try {
            val id = Uuid.random()
            val first = rig.manager.getOrCreate(id)
            val other = rig.manager.getOrCreate(Uuid.random())
            runBlocking { first.initialize(load = { Conversation.ofId(id) }) }
            first.update { it.copy(title = "first") }
            assertSame(first, rig.manager.getOrCreate(id))
            assertNotSame(first, other)
            assertEquals("", other.state.value.title)
            assertEquals(2, rig.manager.snapshot().size)
        } finally {
            rig.close()
        }
    }

    @Test
    fun `idle removal waits for every UI or SSE reference to be released`() {
        val rig = Rig()
        try {
            val id = Uuid.random()
            val session = rig.manager.acquire(id)
            assertSame(session, rig.manager.acquire(id))
            rig.manager.release(id)
            rig.manager.removeIfIdle(session)
            assertSame(session, rig.manager.get(id))
            rig.manager.release(id)
            rig.manager.removeIfIdle(session)
            assertNull(rig.manager.get(id))

            val replacement = rig.manager.getOrCreate(id)
            rig.manager.removeIfIdle(session)
            assertSame(replacement, rig.manager.get(id))
        } finally {
            rig.close()
        }
    }

    @Test
    fun `cancelled scoped operation releases its session reference`() = runBlocking {
        val rig = Rig()
        try {
            val id = Uuid.random()
            val operation = rig.manager.launchWithSession(id) { awaitCancellation() }
            val session = requireNotNull(rig.manager.get(id))
            assertTrue(session.isInUse)
            operation.cancel()
            operation.join()
            assertFalse(session.isInUse)
            rig.manager.removeIfIdle(session)
            assertNull(rig.manager.get(id))
        } finally {
            rig.close()
        }
    }

    @Test
    fun `generation and queued messages retain sessions after observers leave`() {
        val rig = Rig()
        try {
            val session = rig.manager.getOrCreate(Uuid.random())
            val job = rig.scope.launch(start = CoroutineStart.LAZY) { awaitCancellation() }
            session.setJob(job)
            rig.manager.removeIfIdle(session)
            assertSame(session, rig.manager.get(session.id))
            session.inbox.enqueue(listOf(UIMessagePart.Text("next")))
            job.cancel()
            session.inbox.pause()
            rig.manager.removeIfIdle(session)
            assertSame(session, rig.manager.get(session.id))
            assertEquals(listOf(session), rig.completions)
        } finally {
            rig.close()
        }
    }

    @Test
    fun `job observer follows sessions created and recreated after subscription`() = runBlocking {
        val rig = Rig()
        try {
            val id = Uuid.random()
            val observed = mutableListOf<Job?>()
            val observer = rig.scope.launch {
                rig.manager.getGenerationJobStateFlow(id).collect { observed.add(it) }
            }
            withTimeout(2_000) {
                rig.manager.getGenerationJobStateFlow(id).first { it == null }
                val first = rig.manager.getOrCreate(id)
                val firstJob = rig.scope.launch(start = CoroutineStart.LAZY) { awaitCancellation() }
                first.setJob(firstJob)
                rig.manager.getGenerationJobStateFlow(id).first { it === firstJob }
                assertSame(firstJob, observed.last())

                firstJob.cancel()
                firstJob.join()
                rig.manager.removeIfIdle(first)
                assertNull(observed.last())

                val second = rig.manager.getOrCreate(id)
                val secondJob = rig.scope.launch(start = CoroutineStart.LAZY) { awaitCancellation() }
                second.setJob(secondJob)
                rig.manager.getGenerationJobStateFlow(id).first { it === secondJob }
                assertSame(secondJob, observed.last())
                assertNotSame(first, second)
            }
            observer.cancel()
        } finally {
            rig.close()
        }
    }

    @Test
    fun `cleanup clears observed job registry and cancels every generation`() = runBlocking {
        val rig = Rig()
        try {
            val jobs = mutableMapOf<Uuid, Job?>()
            var observed: Map<Uuid, Job?> = emptyMap()
            val observer = rig.scope.launch {
                rig.manager.getConversationJobs().collect { observed = it }
            }
            repeat(2) {
                val session = rig.manager.getOrCreate(Uuid.random())
                val job = rig.scope.launch(start = CoroutineStart.LAZY) { awaitCancellation() }
                jobs[session.id] = job
                session.setJob(job)
            }
            assertEquals(jobs, observed)
            rig.manager.cleanup()
            assertTrue(observed.isEmpty())
            assertTrue(rig.manager.snapshot().isEmpty())
            jobs.values.forEach { assertTrue(it!!.isCancelled) }
            observer.cancel()
        } finally {
            rig.close()
        }
    }

    @Test
    fun `flow accessors do not pin placeholder sessions in the registry`() = runTest {
        val manager = ConversationSessionManager(
            scope = this,
            store = FakeConversationStore(),
            createInitialConversation = { Conversation.ofId(it) },
            onGenerationFinished = { _, _ -> },
        )
        try {
            val ids = List(4) { Uuid.random() }
            ids.forEach { id ->
                // 只为读一个 Flow（Web API 按 id 读会话、浮动窗读状态）就会建出一条会话
                manager.getConversationFlow(id)
                manager.getInboxFlow(id)
            }
            assertEquals("读 Flow 建出的占位会话同样会进注册表", 4, manager.snapshot().size)

            advanceTimeBy(5_001) // ConversationSession 的空闲回收阈值是 5s
            runCurrent()
            assertTrue(
                "占位会话既没有引用方也没有任务，必须被空闲检查回收，实际还剩 " +
                    manager.snapshot().map { it.id }.toString(),
                manager.snapshot().isEmpty(),
            )
        } finally {
            manager.cleanup()
        }
    }

    @Test
    fun `placeholder reclamation never drops a session that has data or a holder`() = runTest {
        val manager = ConversationSessionManager(
            scope = this,
            store = FakeConversationStore(),
            createInitialConversation = { Conversation.ofId(it) },
            onGenerationFinished = { _, _ -> },
        )
        try {
            val loading = manager.getOrCreate(Uuid.random())
            loading.initialize(load = { Conversation.ofId(loading.id) })
            val held = manager.acquire(Uuid.random())

            advanceTimeBy(5_001)
            runCurrent()

            assertSame("已经有数据的会话不能因为占位回收被丢掉", loading, manager.get(loading.id))
            assertSame("页面还持有引用时不能回收", held, manager.get(held.id))
        } finally {
            manager.cleanup()
        }
    }

    /**
     * 退出之后必须能被回收：这是「页面走了、会话还在」的最直接断言。
     *
     * 本用例与模拟器上的 `ConversationSessionPageEntryExitTest` 是同一件事的两层：
     * 这里跑 JVM，几秒钟就能判定；那边在设备上再跑一遍真进程的 PSS。
     */
    @Test
    fun `evicted sessions are collectable after the page leaves`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val manager = ConversationSessionManager(
            scope = scope,
            store = FakeConversationStore(),
            createInitialConversation = { Conversation.ofId(it) },
            onGenerationFinished = { _, _ -> },
        )
        val references = ArrayList<WeakReference<ConversationSession>>(4)
        try {
            val id = Uuid.random()
            repeat(4) { round ->
                val conversation = Conversation.ofId(id).updateCurrentMessages(
                    List(50) { index -> UIMessage.user("m$index") },
                )
                val session = manager.acquire(id)
                runBlocking { session.initialize(load = { conversation }) }
                manager.release(id)
                manager.removeIfIdle(session)
                assertNull("第 $round 轮离开后会话必须从注册表移除", manager.get(id))
                references += WeakReference(session)
            }

            val survivors = awaitCollected(references)
            val children = scope.coroutineContext[Job]?.children?.count() ?: -1
            println("RM064_PERF survivors=$survivors scopeChildren=$children")
            assertEquals(
                "退出页面后仍有 $survivors 个会话被持有（scopeChildren=$children）",
                0,
                survivors,
            )
        } finally {
            manager.cleanup()
            scope.cancel()
        }
    }

    /**
     * 等被回收的会话真正变成垃圾。`release()` 排的空闲检查是 `scope.launch` 出去的，
     * `cleanup()` 取消之后还要等调度器跑完才松开最后一个引用，所以给一个有界窗口（默认 2s）。
     */
    private fun awaitCollected(
        references: List<WeakReference<ConversationSession>>,
        timeoutMs: Long = 2_000,
    ): Int {
        val deadline = System.currentTimeMillis() + timeoutMs
        var alive = references.count { it.get() != null }
        while (alive > 0 && System.currentTimeMillis() < deadline) {
            System.gc()
            Thread.sleep(50)
            alive = references.count { it.get() != null }
        }
        return alive
    }
}
