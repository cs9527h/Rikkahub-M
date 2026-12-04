package me.rerere.rikkahub.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.deleteMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class ConversationSessionTest {
    @Test
    fun `duplicate local retry never starts or cancels active generation`() = runTest {
        val id = Uuid.random()
        val session = ConversationSession(id, Conversation.ofId(id), this, FakeConversationStore(), {})
        val firstStarted = CompletableDeferred<Unit>()
        val firstMayFinish = CompletableDeferred<Unit>()
        val first = launch(start = CoroutineStart.LAZY) {
            firstStarted.complete(Unit)
            firstMayFinish.await()
        }

        assertTrue(session.tryStartJobWhenIdle { first })
        firstStarted.await()
        assertFalse(session.tryStartJobWhenIdle { error("duplicate must not create a second job") })
        assertSame(first, session.getJob())
        assertTrue(first.isActive)

        firstMayFinish.complete(Unit)
        first.join()
        assertTrue(session.tryStartJobWhenIdle { launch(start = CoroutineStart.LAZY) {} })
        runCurrent()
        assertNull(session.getJob())
    }

    @Test
    fun `metadata edits survive reopening and final generation save`() = runBlocking {
        val id = Uuid.random()
        val oldAssistant = Uuid.random()
        val targetAssistant = Uuid.random()
        val store =
            FakeConversationStore(Conversation.ofId(id, assistantId = oldAssistant).copy(folderId = Uuid.random()))
        val session = ConversationSession(id, Conversation.ofId(id), this, store, {})
        session.initialize(load = { store.persisted })
        val streaming = session.update { it.updateCurrentMessages(listOf(partialReply())) }

        session.updateMetadata(
            transform = { it.copy(isPinned = !it.isPinned) },
            persist = { store.persisted = store.persisted!!.copy(isPinned = it.isPinned) },
        )
        session.updateMetadata(
            transform = { it.copy(assistantId = targetAssistant, folderId = null) },
            persist = { store.persisted = store.persisted!!.copy(assistantId = it.assistantId, folderId = null) },
        )

        session.initialize(load = { error("Returning to an active conversation must not reload its messages") })
        assertTrue(session.state.value.isPinned)
        assertEquals(targetAssistant, session.state.value.assistantId)
        assertNull(session.state.value.folderId)
        assertEquals(streaming.messageNodes, session.state.value.messageNodes)
        assertTrue(store.persisted!!.messageNodes.isEmpty())

        session.finishGeneration()
        val persisted = store.persisted!!
        assertTrue(persisted.isPinned)
        assertEquals(targetAssistant, persisted.assistantId)
        assertNull(persisted.folderId)
        assertEquals(streaming.currentMessages.single().id, persisted.currentMessages.single().id)
    }

    @Test
    fun `draft folder follows selection until the first save then stays fixed`() = runBlocking {
        val id = Uuid.random()
        val firstFolder = Uuid.random()
        val secondFolder = Uuid.random()
        val store = FakeConversationStore()
        val session = ConversationSession(id, Conversation.ofId(id), this, store, {})
        session.initialize(load = { null }, create = { Conversation.ofId(id) })

        assertTrue(session.updateDraft { it.copy(folderId = firstFolder) })
        session.flush()
        assertTrue("An empty draft must not be saved just because its folder changed", store.writes.isEmpty())
        assertTrue(session.updateDraft { it.copy(folderId = secondFolder) })

        session.update { it.updateCurrentMessages(listOf(UIMessage.user("hello"))) }
        session.flush()
        assertEquals(secondFolder, store.persisted!!.folderId)

        assertFalse(session.updateDraft { it.copy(folderId = firstFolder) })
        assertEquals(secondFolder, session.state.value.folderId)
    }

    @Test
    fun `metadata edit loads history when the conversation has no initialized session`() = runBlocking {
        val id = Uuid.random()
        var persisted = Conversation.ofId(id, assistantId = Uuid.random())
            .updateCurrentMessages(listOf(UIMessage.user("existing history")))
        val session = ConversationSession(id, Conversation.ofId(id), this, FakeConversationStore(), {})
        session.initialize(load = { persisted })
        session.updateMetadata(
            transform = { it.copy(isPinned = !it.isPinned) },
            persist = { persisted = persisted.copy(isPinned = it.isPinned) },
        )
        session.initialize(load = { error("Must keep the initialized session") })
        assertEquals(persisted, session.state.value)
        assertEquals("existing history", session.state.value.currentMessages.single().toText())
    }

    @Test
    fun `concurrent pin toggles persist in order without replacing streamed messages`() = runBlocking {
        val id = Uuid.random()
        var persisted = Conversation.ofId(id)
        val session = ConversationSession(id, persisted, this, FakeConversationStore(), {})
        session.initialize(load = { persisted })
        val allowFirstSave = CompletableDeferred<Unit>()
        val writtenPins = mutableListOf<Boolean>()
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            session.updateMetadata(
                transform = { it.copy(isPinned = !it.isPinned) },
                persist = {
                    allowFirstSave.await()
                    persisted = persisted.copy(isPinned = it.isPinned)
                    writtenPins.add(it.isPinned)
                },
            )
        }
        val second = launch(start = CoroutineStart.UNDISPATCHED) {
            session.updateMetadata(
                transform = { it.copy(isPinned = !it.isPinned) },
                persist = {
                    persisted = persisted.copy(isPinned = it.isPinned)
                    writtenPins.add(it.isPinned)
                },
            )
        }
        // 第二次修改要等第一次落库完成，内存和数据库的先后始终一致
        assertTrue(session.state.value.isPinned)
        assertFalse(second.isCompleted)
        val streaming = session.update { it.updateCurrentMessages(listOf(partialReply())) }
        allowFirstSave.complete(Unit)
        first.join()
        second.join()
        assertEquals(listOf(true, false), writtenPins)
        assertFalse(persisted.isPinned)
        assertFalse(session.state.value.isPinned)
        assertEquals(streaming.messageNodes, session.state.value.messageNodes)
    }

    @Test
    fun `returning to a generating conversation retains reasoning and partial reply`() = runBlocking {
        val id = Uuid.random()
        val persisted = Conversation.ofId(id)
        val session = ConversationSession(id, persisted, this, FakeConversationStore(), {})
        session.initialize(load = { persisted })
        val streaming = session.update { it.updateCurrentMessages(listOf(partialReply())) }

        val otherId = Uuid.random()
        val other = ConversationSession(otherId, Conversation.ofId(otherId), this, FakeConversationStore(), {})
        other.initialize(load = { Conversation.ofId(otherId, assistantId = Uuid.random()) })

        // Android 重新创建 ViewModel、Web 重连及再次发送都会调用初始化。
        repeat(3) { session.initialize(load = { error("Must not reload an active session") }) }
        assertEquals(streaming, session.state.value)
        assertTrue(other.state.value.currentMessages.isEmpty())
    }

    @Test
    fun `concurrent initialization loads once without blocking another conversation`() = runBlocking {
        val id = Uuid.random()
        val initial = Conversation.ofId(id)
        val session = ConversationSession(id, initial, this, FakeConversationStore(), {})
        val loaded = CompletableDeferred<Conversation>()
        var loads = 0
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            session.initialize(load = {
                loads++
                loaded.await()
            })
        }
        val second = launch(start = CoroutineStart.UNDISPATCHED) {
            session.initialize(load = {
                loads++
                initial
            })
        }
        val otherId = Uuid.random()
        val other = ConversationSession(otherId, Conversation.ofId(otherId), this, FakeConversationStore(), {})
        other.initialize(load = { Conversation.ofId(otherId) })
        assertFalse(first.isCompleted)
        assertFalse(second.isCompleted)

        val persisted = initial.updateCurrentMessages(listOf(UIMessage.user("history")))
        loaded.complete(persisted)
        first.join()
        second.join()
        assertEquals(1, loads)
        assertEquals(persisted, session.state.value)
    }

    @Test
    fun `updates are rejected until the conversation is loaded`() = runBlocking {
        val id = Uuid.random()
        val session = ConversationSession(id, Conversation.ofId(id), this, FakeConversationStore(), {})
        val loaded = CompletableDeferred<Conversation>()
        val loading = launch(start = CoroutineStart.UNDISPATCHED) {
            session.initialize(load = { loaded.await() })
        }
        // 在占位的空会话上修改再落库会覆盖掉数据库里的历史
        assertTrue(runCatching { session.update { it.updateCurrentMessages(listOf(partialReply())) } }
            .exceptionOrNull() is IllegalStateException)

        val persisted = Conversation.ofId(id).updateCurrentMessages(listOf(UIMessage.user("history")))
        loaded.complete(persisted)
        loading.join()
        assertEquals(persisted, session.state.value)
        session.update { it.copy(title = "edited") }
        assertEquals("edited", session.state.value.title)
    }

    @Test
    fun `cancelled initial load can be retried`() = runBlocking {
        val id = Uuid.random()
        val initial = Conversation.ofId(id)
        val session = ConversationSession(id, initial, this, FakeConversationStore(), {})
        val loading = launch(start = CoroutineStart.UNDISPATCHED) {
            session.initialize(load = { awaitCancellation() })
        }
        loading.cancel()
        loading.join()
        val persisted = initial.updateCurrentMessages(listOf(UIMessage.user("history")))
        session.initialize(load = { persisted })
        assertEquals(persisted, session.state.value)
    }

    @Test
    fun `flush writes the latest state and skips when nothing changed`() = runBlocking {
        val id = Uuid.random()
        val stored = Conversation.ofId(id).updateCurrentMessages(listOf(UIMessage.user("history")))
        val store = FakeConversationStore(stored)
        val session = ConversationSession(id, Conversation.ofId(id), this, store, {})
        session.initialize(load = { store.persisted })

        session.flush()
        assertTrue(store.writes.isEmpty())

        session.update { it.copy(title = "first") }
        session.update { it.copy(title = "second") }
        session.flush()
        session.flush()
        assertEquals(1, store.writes.size)
        val (previous, current) = store.writes.single()
        // 文件回收按上次落库的状态和这次的差集计算
        assertSame(stored, previous)
        assertEquals("second", current.title)
    }

    @Test
    fun `a flush waiting for an earlier write still persists the newest state`() = runBlocking {
        val id = Uuid.random()
        val store = FakeConversationStore(Conversation.ofId(id).updateCurrentMessages(listOf(UIMessage.user("a"))))
        val session = ConversationSession(id, Conversation.ofId(id), this, store, {})
        session.initialize(load = { store.persisted })
        val allowWrite = CompletableDeferred<Unit>()
        store.beforeWrite = { allowWrite.await() }

        session.update { it.copy(title = "first") }
        val first = launch(start = CoroutineStart.UNDISPATCHED) { session.flush() }
        session.update { it.copy(title = "second") }
        val second = launch(start = CoroutineStart.UNDISPATCHED) { session.flush() }
        allowWrite.complete(Unit)
        first.join()
        second.join()
        assertEquals(listOf("first", "second"), store.writes.map { it.second.title })
        assertEquals("second", store.persisted?.title)
    }

    @Test
    fun `column updates on a clean session do not leave a full write behind`() = runBlocking {
        val id = Uuid.random()
        val store = FakeConversationStore(Conversation.ofId(id).updateCurrentMessages(listOf(UIMessage.user("a"))))
        val session = ConversationSession(id, Conversation.ofId(id), this, store, {})
        session.initialize(load = { store.persisted })

        session.updateMetadata(transform = { it.copy(title = "generated") }, persist = {})
        session.flush()
        assertTrue(store.writes.isEmpty())

        // 有只改了内存的内容时，按列落库不能把它标记成已写入
        session.update { it.copy(chatSuggestions = listOf("next")) }
        session.updateMetadata(transform = { it.copy(isPinned = true) }, persist = {})
        session.flush()
        assertEquals(listOf("next"), store.writes.single().second.chatSuggestions)
    }

    @Test
    fun `new conversation is not written until it has content`() = runBlocking {
        val id = Uuid.random()
        val store = FakeConversationStore()
        val session = ConversationSession(id, Conversation.ofId(id), this, store, {})
        session.initialize(load = { null }, create = { Conversation.ofId(id, newConversation = true) })

        session.flush()
        assertTrue(store.writes.isEmpty())

        session.update { it.updateCurrentMessages(listOf(UIMessage.user("hello"))) }
        session.flush()
        assertNull(store.writes.single().first)
        session.update { it.copy(title = "named") }
        session.flush()
        assertEquals("hello", store.writes.last().first?.currentMessages?.single()?.toText())
    }

    @Test
    fun `replace waits for jobs and in-flight writes before swapping in a fresh conversation`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val id = Uuid.random()
        val stored = Conversation.ofId(id).updateCurrentMessages(listOf(UIMessage.user("a")))
        val store = FakeConversationStore(stored)
        val session = ConversationSession(id, Conversation.ofId(id), scope, store, {})
        try {
            session.initialize(load = { store.persisted })
            val generation = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    awaitCancellation()
                } finally {
                    session.update { it.updateCurrentMessages(it.currentMessages + partialReply()) }
                    session.finishGeneration()
                }
            }
            session.setJob(generation)
            val incarnation = session.incarnation
            val deletedSnapshots = mutableListOf<Conversation?>()

            session.replace(Conversation.ofId(id, newConversation = true), existsInDatabase = false) { previous ->
                deletedSnapshots.add(previous)
                store.persisted = null
            }

            assertTrue(generation.isCompleted)
            // 删库拿到的是生成收尾之后的内容，附件可以一起清理
            assertEquals(2, deletedSnapshots.single()?.currentMessages?.size)
            assertTrue(session.state.value.messageNodes.isEmpty())
            assertFalse(session.existsInDatabase)
            assertEquals(incarnation + 1, session.incarnation)

            session.update { it.updateCurrentMessages(listOf(UIMessage.user("fresh"))) }
            session.flush()
            assertNull(store.writes.last().first)
            assertEquals("fresh", store.persisted?.currentMessages?.single()?.toText())
        } finally {
            session.cleanup()
            scope.cancel()
        }
    }

    @Test
    fun `metadata from before a replace is dropped even if it was waiting for the write lock`() = runBlocking {
        val id = Uuid.random()
        val store = FakeConversationStore(Conversation.ofId(id).updateCurrentMessages(listOf(UIMessage.user("a"))))
        val session = ConversationSession(id, Conversation.ofId(id), this, store, {})
        session.initialize(load = { store.persisted })
        val incarnation = session.incarnation
        val deleting = CompletableDeferred<Unit>()
        val allowDelete = CompletableDeferred<Unit>()

        val replacing = launch(start = CoroutineStart.UNDISPATCHED) {
            session.replace(Conversation.ofId(id), existsInDatabase = false) {
                deleting.complete(Unit)
                allowDelete.await()
                store.persisted = null
            }
        }
        deleting.await()
        // 删库还没完成时代次没变，锁外检查会放行；等锁之后必须在锁内发现会话已经换掉
        assertEquals(incarnation, session.incarnation)
        var written = true
        val titling = launch(start = CoroutineStart.UNDISPATCHED) {
            written = session.updateMetadata(
                transform = { it.copy(title = "stale title") },
                persist = { error("Must not persist into a deleted conversation") },
                expectedIncarnation = incarnation,
            )
        }
        allowDelete.complete(Unit)
        replacing.join()
        titling.join()

        assertFalse(written)
        assertEquals("", session.state.value.title)
        session.flush()
        assertTrue(store.writes.isEmpty())
    }

    @Test
    fun `replace waits for a load in progress so the old row cannot come back`() = runBlocking {
        val id = Uuid.random()
        val store = FakeConversationStore()
        val session = ConversationSession(id, Conversation.ofId(id), this, store, {})
        val loaded = CompletableDeferred<Conversation>()
        val loading = launch(start = CoroutineStart.UNDISPATCHED) {
            session.initialize(load = { loaded.await() })
        }
        val replacing = launch(start = CoroutineStart.UNDISPATCHED) {
            session.replace(Conversation.ofId(id), existsInDatabase = false) {}
        }
        assertFalse(replacing.isCompleted)
        loaded.complete(Conversation.ofId(id).updateCurrentMessages(listOf(UIMessage.user("deleted history"))))
        loading.join()
        replacing.join()
        assertTrue(session.state.value.messageNodes.isEmpty())
        assertFalse(session.existsInDatabase)
    }

    @Test
    fun `idle eviction persists memory-only edits of a stored conversation`() = runTest {
        val id = Uuid.random()
        val store = FakeConversationStore(Conversation.ofId(id).updateCurrentMessages(listOf(UIMessage.user("a"))))
        var evicted = false
        val session = ConversationSession(id, Conversation.ofId(id), backgroundScope, store, { evicted = true })
        session.initialize(load = { store.persisted })
        session.update { it.copy(title = "translated") }
        session.acquire()
        session.release()
        advanceTimeBy(6_000)
        runCurrent()
        assertTrue(evicted)
        assertEquals("translated", store.persisted?.title)
    }

    @Test
    fun `idle eviction does not create a conversation that was only opened`() = runTest {
        val id = Uuid.random()
        val store = FakeConversationStore()
        var evicted = false
        val session = ConversationSession(id, Conversation.ofId(id), backgroundScope, store, { evicted = true })
        session.initialize(
            load = { null },
            create = { Conversation.ofId(id).updateCurrentMessages(listOf(UIMessage.assistant("preset greeting"))) },
        )
        session.update { it.copy(workspaceCwd = "/workspace/project") }
        session.acquire()
        session.release()
        advanceTimeBy(6_000)
        runCurrent()
        assertTrue(evicted)
        assertTrue(store.writes.isEmpty())
    }

    @Test
    fun `failed stream persists partial content for a recreated session`() = runBlocking {
        val id = Uuid.random()
        val store = FakeConversationStore(Conversation.ofId(id))
        val session = ConversationSession(id, Conversation.ofId(id), this, store, {})
        session.initialize(load = { store.persisted })
        val failure = IllegalStateException("connection lost")
        val result = runCatching {
            flow {
                emit(partialReply())
                throw failure
            }.onCompletion {
                session.finishGeneration()
            }.collect { message ->
                session.update { it.updateCurrentMessages(listOf(message)) }
            }
        }
        assertSame(failure, result.exceptionOrNull())
        val reopened = ConversationSession(id, Conversation.ofId(id), this, FakeConversationStore(), {})
        reopened.initialize(load = { store.persisted })
        val parts = reopened.state.value.currentMessages.single().parts
        assertEquals("thinking so far", (parts[0] as UIMessagePart.Reasoning).reasoning)
        assertNotNull((parts[0] as UIMessagePart.Reasoning).finishedAt)
        assertEquals(UIMessagePart.Text("partial reply"), parts[1])
        val tool = parts[2] as UIMessagePart.Tool
        assertEquals("edit_file", tool.toolName)
        assertEquals(listOf(UIMessagePart.Text("file updated")), tool.output)
    }

    @Test
    fun `cancelled generation waits for partial content to be persisted`() = runBlocking {
        val id = Uuid.random()
        val store = FakeConversationStore(Conversation.ofId(id))
        val session = ConversationSession(id, Conversation.ofId(id), this, store, {})
        session.initialize(load = { store.persisted })
        val saving = CompletableDeferred<Unit>()
        val allowSave = CompletableDeferred<Unit>()
        store.beforeWrite = {
            saving.complete(Unit)
            allowSave.await()
        }
        val generation = launch(start = CoroutineStart.UNDISPATCHED) {
            flow {
                emit(partialReply())
                awaitCancellation()
            }.onCompletion {
                session.finishGeneration()
            }.collect { message ->
                session.update { it.updateCurrentMessages(listOf(message)) }
            }
        }
        session.setJob(generation)
        generation.cancel()
        saving.await()
        assertFalse(generation.isCompleted)
        assertTrue(session.isInUse)
        allowSave.complete(Unit)
        generation.join()
        assertNull(session.getJob())
        val persisted = store.persisted!!
        assertEquals(session.state.value, persisted)
        assertEquals("partial reply", (persisted.currentMessages.single().parts[1] as UIMessagePart.Text).text)
        session.cleanup()
    }

    @Test
    fun `failed history load leaves session uninitialized and cannot save partial nodes`() = runBlocking {
        val id = Uuid.random()
        val original = Conversation.ofId(id).updateCurrentMessages(listOf(UIMessage.user("history")))
        val store = FakeConversationStore(original)
        val session = ConversationSession(id, Conversation.ofId(id), this, store, {})
        val failure = IllegalStateException("CursorWindow page failed")
        val result = runCatching { session.initialize(load = { throw failure }) }
        assertSame(failure, result.exceptionOrNull())
        assertFalse(session.isInitialized)
        assertTrue(runCatching { session.update { it.copy(title = "edit") } }.isFailure)
        session.flush()
        assertTrue(store.writes.isEmpty())
        assertSame(original, store.persisted)
    }

    @Test
    fun `title CAS rejects slow requests after manual rename including ABA`() = runBlocking {
        val id = Uuid.random()
        val store = FakeConversationStore(Conversation.ofId(id))
        val session = ConversationSession(id, Conversation.ofId(id), this, store, {})
        session.initialize(load = { store.persisted })
        val revision = session.titleRevision
        session.updateMetadata({ it.copy(title = "manual") }, { store.persisted = it })
        session.updateMetadata({ it.copy(title = "") }, { store.persisted = it })
        var written = false
        assertFalse(session.updateMetadata(
            transform = { it.copy(title = "late automatic") },
            persist = { written = true },
            expectedTitleRevision = revision,
        ))
        assertFalse(written)
        assertEquals("", session.state.value.title)
        val currentRevision = session.titleRevision
        session.update { it.copy(isPinned = true) }
        assertTrue(session.updateMetadata(
            transform = { it.copy(title = "fresh automatic") },
            persist = { store.persisted = it },
            expectedTitleRevision = currentRevision,
        ))
        assertEquals("fresh automatic", store.persisted!!.title)
        assertTrue(session.state.value.isPinned)
    }

    @Test
    fun `replace closes registration before waiting and permits intentional new turns after deletion`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val id = Uuid.random()
        val store = FakeConversationStore(Conversation.ofId(id))
        val session = ConversationSession(id, Conversation.ofId(id), scope, store, {})
        try {
            session.initialize(load = { store.persisted })
            val cleaning = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            val old = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) {
                        cleaning.complete(Unit)
                        finish.await()
                        session.finishGeneration()
                    }
                }
            }
            session.setJob(old)
            val replacement = launch(start = CoroutineStart.UNDISPATCHED) {
                session.replace(Conversation.ofId(id), existsInDatabase = false) { store.persisted = null }
            }
            cleaning.await()
            assertFalse(session.canStartNextTurn)
            var ran = false
            val contender = scope.launch(start = CoroutineStart.LAZY) { ran = true }
            session.setJob(contender)
            assertTrue(contender.isCancelled)
            assertFalse(replacement.isCompleted)
            finish.complete(Unit)
            replacement.join()
            assertFalse(ran)
            assertNull(store.persisted)
            session.flush()
            assertNull(store.persisted)
            assertTrue(session.canStartNextTurn)
            val afterDelete = scope.launch(start = CoroutineStart.LAZY) {
                ran = true
                session.update { it.updateCurrentMessages(listOf(UIMessage.user("intentional new turn"))) }
                session.flush()
            }
            session.setJob(afterDelete)
            afterDelete.join()
            assertTrue(ran)
            assertEquals("intentional new turn", store.persisted!!.currentMessages.single().toText())
        } finally {
            session.cleanup()
            scope.cancel()
        }
    }

    @Test
    fun `deleting streamed message joins final save and blocks replacement chunks`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val id = Uuid.random()
        val reply = UIMessage.assistant("first chunk")
        val store = FakeConversationStore(Conversation.ofId(id))
        val session = ConversationSession(id, Conversation.ofId(id), scope, store, {})
        try {
            session.initialize(load = { store.persisted })
            val finish = CompletableDeferred<Unit>()
            val cleaning = CompletableDeferred<Unit>()
            val nextChunk = CompletableDeferred<Unit>()
            val stream = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    session.update { it.updateCurrentMessages(listOf(reply)) }
                    nextChunk.await()
                    session.update {
                        it.updateCurrentMessages(
                            listOf(reply.copy(parts = listOf(UIMessagePart.Text("late chunk"))))
                        )
                    }
                } finally {
                    withContext(NonCancellable) {
                        cleaning.complete(Unit)
                        finish.await()
                        session.finishGeneration()
                    }
                }
            }
            session.setJob(stream)
            val deletion = launch(start = CoroutineStart.UNDISPATCHED) {
                session.withStoppedJobs(pauseInbox = true) {
                    session.update { checkNotNull(it.deleteMessage(reply.id)) }
                    session.flush()
                }
            }
            cleaning.await()
            var successorRan = false
            val successor = scope.launch(start = CoroutineStart.LAZY) { successorRan = true }
            session.setJob(successor)
            assertTrue(successor.isCancelled)
            finish.complete(Unit)
            deletion.join()
            nextChunk.complete(Unit)
            stream.join()
            assertFalse(successorRan)
            assertTrue(session.state.value.messageNodes.isEmpty())
            assertTrue(store.persisted!!.messageNodes.isEmpty())
            assertTrue(session.inbox.state.value.paused)
        } finally {
            session.cleanup()
            scope.cancel()
        }
    }

    private fun partialReply() = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = listOf(
            UIMessagePart.Reasoning("thinking so far", finishedAt = null),
            UIMessagePart.Text("partial reply"),
            UIMessagePart.Tool(
                toolCallId = "edit-1",
                toolName = "edit_file",
                input = "{}",
                output = listOf(UIMessagePart.Text("file updated")),
            ),
        ),
    )

    @Test
    fun `stop does not resume queued approval when predecessor cancels immediately`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val id = Uuid.random()
        val session = ConversationSession(id, Conversation.ofId(id), scope, FakeConversationStore(), {})
        try {
            var saved = false
            val first = scope.launch(start = CoroutineStart.LAZY) { awaitCancellation() }
            session.setJob(first)
            val second = scope.launch(start = CoroutineStart.LAZY) {
                afterPreviousGeneration(first) { saved = true }
            }
            session.setJob(second, cancelPrevious = false)
            session.cancelJobs().forEach { it.join() }
            assertFalse(saved)
            assertTrue(first.isCancelled)
            assertTrue(second.isCancelled)
        } finally {
            session.cleanup()
            scope.cancel()
        }
    }

    @Test
    fun `queued approvals preserve a decision while its save is suspended`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val id = Uuid.random()
        val completions = mutableListOf<Throwable?>()
        val session = ConversationSession(
            id,
            Conversation.ofId(id),
            scope,
            FakeConversationStore(),
            {},
            { _, cause -> completions.add(cause) }
        )
        try {
            val save = CompletableDeferred<Unit>()
            val decisions = mutableListOf<String>()
            val first = scope.launch(start = CoroutineStart.LAZY) {
                afterPreviousGeneration(null) {
                    save.await()
                    decisions.add("A")
                }
            }
            session.setJob(first, cancelPrevious = false)
            val second = scope.launch(start = CoroutineStart.LAZY) {
                afterPreviousGeneration(first) { decisions.add("B") }
            }
            session.setJob(second, cancelPrevious = false)
            assertTrue(first.isActive)
            assertTrue(decisions.isEmpty())
            save.complete(Unit)
            second.join()
            assertEquals(listOf("A", "B"), decisions)
            assertEquals(listOf<Throwable?>(null), completions)
            assertNull(session.getJob())
        } finally {
            session.cleanup()
            scope.cancel()
        }
    }

    @Test
    fun `stopping queued approvals waits for all predecessors to stop`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val id = Uuid.random()
        val session = ConversationSession(id, Conversation.ofId(id), scope, FakeConversationStore(), {})
        try {
            val cleanup = CompletableDeferred<Unit>()
            val first = scope.launch(start = CoroutineStart.LAZY) {
                afterPreviousGeneration(null) {
                    try {
                        awaitCancellation()
                    } finally {
                        withContext(NonCancellable) { cleanup.await() }
                    }
                }
            }
            session.setJob(first, cancelPrevious = false)
            val second = scope.launch(start = CoroutineStart.LAZY) {
                afterPreviousGeneration(first) { error("Must not execute") }
            }
            session.setJob(second, cancelPrevious = false)
            val third = scope.launch(start = CoroutineStart.LAZY) {
                afterPreviousGeneration(second) { error("Must not execute") }
            }
            session.setJob(third, cancelPrevious = false)
            val stopped = session.cancelJobs()
            assertTrue(first.isCancelled)
            assertTrue(second.isCancelled)
            assertFalse(third.isCompleted)
            cleanup.complete(Unit)
            stopped.forEach { it.join() }
            assertTrue(third.isCompleted)
            assertTrue(first.isCompleted)
            assertTrue(second.isCompleted)
            assertNull(session.getJob())
        } finally {
            session.cleanup()
            scope.cancel()
        }
    }

    @Test
    fun `replaced job finishing late cannot clear successor or advance queue`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val completions = mutableListOf<Throwable?>()
        val id = Uuid.random()
        val session = ConversationSession(
            id,
            Conversation.ofId(id),
            scope,
            FakeConversationStore(),
            {},
            { _, cause -> completions.add(cause) }
        )
        try {
            val releaseOld = CompletableDeferred<Unit>()
            val releaseNew = CompletableDeferred<Unit>()
            val old = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) { releaseOld.await() }
                }
            }
            session.setJob(old)
            val successor = scope.launch(start = CoroutineStart.LAZY) { releaseNew.await() }
            session.setJob(successor)

            releaseOld.complete(Unit)
            old.join()
            assertSame(successor, session.getJob())
            assertTrue(completions.isEmpty())

            releaseNew.complete(Unit)
            successor.join()
            assertNull(session.getJob())
            assertEquals(listOf<Throwable?>(null), completions)
        } finally {
            session.cleanup()
            scope.cancel()
        }
    }

    @Test
    fun `instant completion does not leave a stale generation job`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val id = Uuid.random()
        val session = ConversationSession(id, Conversation.ofId(id), scope, FakeConversationStore(), {})
        try {
            session.setJob(scope.launch(start = CoroutineStart.LAZY) {})
            assertNull(session.getJob())
            assertFalse(session.isGenerating)
        } finally {
            session.cleanup()
            scope.cancel()
        }
    }

    @Test
    fun `generation start time is recorded before the job runs`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val id = Uuid.random()
        val session = ConversationSession(id, Conversation.ofId(id), scope, FakeConversationStore(), {})
        try {
            var seenByJob: Long? = null
            // 立刻失败的任务报错时，开始时间必须已经记下，否则这次的错误会被当成上一轮的
            session.setJob(scope.launch(start = CoroutineStart.LAZY) { seenByJob = session.generationStartedAt.value })
            assertNotNull(seenByJob)
            assertTrue(seenByJob!! <= System.currentTimeMillis())
        } finally {
            session.cleanup()
            scope.cancel()
        }
    }

    @Test
    fun `pending messages retain session even when queue is paused and page has no references`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val id = Uuid.random()
        val session = ConversationSession(id, Conversation.ofId(id), scope, FakeConversationStore(), {})
        try {
            assertFalse(session.isInUse)
            session.inbox.enqueue(listOf(UIMessagePart.Text("next")))
            session.inbox.pause()
            assertTrue(session.isInUse)
        } finally {
            session.cleanup()
            scope.cancel()
        }
    }

    @Test
    fun `windowed history cannot be flushed before full history is loaded`() = runBlocking {
        val id = Uuid.random()
        val full = Conversation.ofId(id).updateCurrentMessages(
            listOf(UIMessage.user("one"), UIMessage.user("two"), UIMessage.user("three"))
        )
        val window = full.copy(
            messageNodes = full.messageNodes.takeLast(1),
            historyStart = 2,
            historyTotal = 3,
            historyComplete = false,
        )
        val session = ConversationSession(id, window, this, FakeConversationStore(), {})
        session.initialize(load = { window })

        assertFalse(session.state.value.historyComplete)
        assertFalse(session.attachmentReferenceSnapshot().sent.historyComplete)
        var refused = false
        try {
            session.flush()
        } catch (_: IllegalStateException) {
            refused = true
        }
        assertTrue("partial history must never be written back over older nodes", refused)
    }

    @Test
    fun `full history replaces a window and only then allows persistence`() = runBlocking {
        val id = Uuid.random()
        val full = Conversation.ofId(id).updateCurrentMessages(
            listOf(UIMessage.user("one"), UIMessage.user("two"), UIMessage.user("three"))
        )
        val window = full.copy(
            messageNodes = full.messageNodes.takeLast(1),
            historyStart = 2,
            historyTotal = 3,
            historyComplete = false,
        )
        val store = FakeConversationStore(full)
        val session = ConversationSession(id, window, this, store, {})
        session.initialize(load = { window })

        session.ensureFullHistory { full }

        assertTrue(session.state.value.historyComplete)
        assertEquals(3, session.state.value.messageNodes.size)
        session.ensureFullHistory { error("already complete") }
        session.update {
            it.updateCurrentMessages(
                listOf(UIMessage.user("one"), UIMessage.user("two"), UIMessage.user("three"), UIMessage.user("four"))
            )
        }
        session.flush()
        assertEquals(4, store.persisted!!.messageNodes.size)
    }

    @Test
    fun `full history load keeps what changed while the database read was in flight`() = runBlocking {
        val id = Uuid.random()
        val stored = Conversation.ofId(id).updateCurrentMessages(
            (0 until 5).map { UIMessage.user("m$it") }
        )
        val window = stored.copy(
            messageNodes = stored.messageNodes.takeLast(2),
            historyStart = 3,
            historyTotal = 5,
            historyComplete = false,
        )
        val store = FakeConversationStore(stored)
        val session = ConversationSession(id, window, this, store, {})
        session.initialize(load = { window })

        // 窗口态下发消息/编辑/导出都会先补全历史；万条会话读库要几百毫秒
        val readStarted = CompletableDeferred<Unit>()
        val readMayReturn = CompletableDeferred<Unit>()
        val loading = launch(start = CoroutineStart.UNDISPATCHED) {
            session.ensureFullHistory {
                readStarted.complete(Unit)
                readMayReturn.await()
                stored
            }
        }
        readStarted.await()
        // 读库期间用户换了标题（这类修改只改内存和单列，不会先补全历史）
        session.update { it.copy(title = "读库时改的标题") }
        readMayReturn.complete(Unit)
        loading.join()

        // 旧的全量快照不能把这一帧的修改盖掉
        assertTrue(session.state.value.historyComplete)
        assertEquals(5, session.state.value.messageNodes.size)
        assertEquals("读库时改的标题", session.state.value.title)

        // 内存比数据库新，必须被算作未落库的修改并写回去
        session.flush()
        assertEquals("读库时改的标题", store.persisted!!.title)
        assertEquals(5, store.persisted!!.messageNodes.size)
    }

    @Test
    fun `full history load without concurrent changes leaves nothing to write`() = runBlocking {
        val id = Uuid.random()
        val full = Conversation.ofId(id).updateCurrentMessages(
            (0 until 3).map { UIMessage.user("m$it") }
        )
        val window = full.copy(
            messageNodes = full.messageNodes.takeLast(1),
            historyStart = 2,
            historyTotal = 3,
            historyComplete = false,
        )
        val store = FakeConversationStore(full)
        val session = ConversationSession(id, window, this, store, {})
        session.initialize(load = { window })

        session.ensureFullHistory { full }

        // 没有任何并发修改时全量快照就是内存与数据库的一致状态，不该留下一次多余落库
        assertEquals(full, session.state.value)
        session.flush()
        assertTrue(store.writes.isEmpty())
    }

    @Test
    fun `completed generation can trim memory without losing database history`() = runBlocking {
        val id = Uuid.random()
        val full = Conversation.ofId(id).updateCurrentMessages(
            listOf(UIMessage.user("one"), UIMessage.user("two"), UIMessage.user("three"))
        )
        val store = FakeConversationStore(full)
        val session = ConversationSession(id, full, this, store, {})
        session.initialize(load = { full })

        assertTrue(session.trimHistoryToRecent(keep = 1))
        assertEquals(1, session.state.value.messageNodes.size)
        assertEquals(2, session.state.value.historyStart)
        assertEquals(3, session.state.value.historyTotal)
        assertFalse(session.state.value.historyComplete)
        assertEquals(3, store.persisted!!.messageNodes.size)

        session.ensureFullHistory { full }
        assertTrue(session.state.value.historyComplete)
        assertEquals(3, session.state.value.messageNodes.size)
    }

    /** 万条会话：窗口 + 一份完整快照，是 120 节点窗口这条验收条件的放大版 */
    private fun longConversation(id: Uuid, total: Int = 10_000): Conversation =
        Conversation.ofId(id).updateCurrentMessages(
            (0 until total).map { UIMessage.user("m$it") }
        )

    @Test
    fun `trimming releases the full node list held by the session`() = runBlocking {
        val id = Uuid.random()
        val full = longConversation(id)
        val store = FakeConversationStore(full)
        val session = ConversationSession(id, full, this, store, {})
        session.initialize(load = { full })

        // 裁剪前会话确实拿着全部 10,000 个节点
        assertEquals(10_000, session.retainedNodeCount)

        assertTrue(session.trimHistoryToRecent(keep = 120))

        // 窗口和写入基线都只剩一页：被裁掉的 9,880 个节点不再被会话引用
        assertEquals(120, session.state.value.messageNodes.size)
        assertEquals(120, session.retainedNodeCount)
        assertEquals(9_880, session.state.value.historyStart)

        // 裁剪不是写库：数据库里的全量历史一条没少
        assertTrue(store.writes.isEmpty())
        assertEquals(10_000, store.persisted!!.messageNodes.size)
    }

    /** 万条会话，每条带一张图片：附件引用缓存会以节点为键把它们记下来 */
    private fun longAttachedConversation(id: Uuid, total: Int = 10_000): Conversation =
        Conversation.ofId(id).updateCurrentMessages(
            (0 until total).map { index ->
                UIMessage.user("m$index")
                    .copy(parts = listOf(UIMessagePart.Image("file:///tmp/attached-$index.png")))
            }
        )

    @Test
    fun `trimming releases the nodes the attachment reference cache is keyed on`() = runBlocking {
        val id = Uuid.random()
        val full = longAttachedConversation(id)
        val store = FakeConversationStore(full)
        val session = ConversationSession(id, full, this, store, {})
        session.initialize(load = { full })

        // ChatService 每次会话更新都会取一次附件引用快照，缓存因此把整份历史的节点收成 IdentityHashMap 的键
        session.attachmentReferenceSnapshot()
        assertEquals(10_000, session.retainedAttachmentCacheCount)

        assertTrue(session.trimHistoryToRecent(keep = 120))

        // 只有状态换成窗口、缓存还留着整份历史的实现会让这个数字停在 10,000，9,880 个节点就仍被引用
        assertEquals(120, session.retainedNodeCount)
        assertEquals(0, session.retainedAttachmentCacheCount)

        // 再取一次快照只重建窗口那一页；窗口外节点的附件仍按 URL 受保护，后台清理不会删掉它们
        val snapshot = session.attachmentReferenceSnapshot()
        assertEquals(120, session.retainedAttachmentCacheCount)
        assertTrue(snapshot.referencesComplete)
        assertTrue("file:///tmp/attached-0.png" in snapshot.protectedUrls)
        assertTrue("file:///tmp/attached-9999.png" in snapshot.protectedUrls)
    }

    @Test
    fun `evicting a session also releases the nodes its attachment cache still holds`() = runBlocking {
        val id = Uuid.random()
        val full = longAttachedConversation(id, total = 2_000)
        val store = FakeConversationStore(full)
        val session = ConversationSession(id, full, this, store, {})
        session.initialize(load = { full })
        session.attachmentReferenceSnapshot()
        assertEquals(2_000, session.retainedAttachmentCacheCount)

        // 注册表回收会话时可能还有页面/事件流短暂持有这个对象，缓存不能继续把历史钉在内存里
        session.cleanup()
        assertEquals(0, session.retainedAttachmentCacheCount)
    }

    @Test
    fun `reloading full history after a trim restores a full write baseline`() = runBlocking {
        val id = Uuid.random()
        val full = longConversation(id)
        val store = FakeConversationStore(full)
        val session = ConversationSession(id, full, this, store, {})
        session.initialize(load = { full })
        assertTrue(session.trimHistoryToRecent(keep = 120))

        // 用户回来编辑/重新生成：先补齐全量，再改一处并落库
        session.ensureFullHistory { full }
        session.update { it.copy(title = "改过标题") }
        session.flush()

        // 落库时的差异基准必须是 10,000 条全量，不能是 120 条窗口
        assertEquals(10_000, store.writes.single().first?.messageNodes?.size)
        assertEquals(10_000, store.persisted!!.messageNodes.size)
        assertEquals("改过标题", store.persisted!!.title)
    }

    @Test
    fun `paging back to the earliest page restores the write baseline`() = runBlocking {
        val id = Uuid.random()
        val full = longConversation(id, total = 300)
        val store = FakeConversationStore(full)
        val session = ConversationSession(id, full, this, store, {})
        session.initialize(load = { full })
        assertTrue(session.trimHistoryToRecent(keep = 120))

        // 一直往前翻，窗口已经覆盖到最早一页 → 被标成完整
        session.replaceHistoryWindow {
            it.copy(
                messageNodes = full.messageNodes,
                historyStart = 0,
                historyTotal = 300,
                historyComplete = true,
            )
        }
        session.update { it.copy(title = "翻到头了") }
        session.flush()

        // 基线跟着窗口一起变成全量，避免下一次 diff 把未加载节点当成已删除
        assertEquals(300, store.writes.single().first?.messageNodes?.size)
        assertEquals(300, store.persisted!!.messageNodes.size)
    }

    @Test
    fun `a failed write keeps the full baseline and can be retried`() = runBlocking {
        val id = Uuid.random()
        val full = longConversation(id, total = 200)
        val store = FakeConversationStore(full)
        var failOnce = true
        store.beforeWrite = {
            if (failOnce) {
                failOnce = false
                error("disk full")
            }
        }
        val session = ConversationSession(id, full, this, store, {})
        session.initialize(load = { full })
        assertTrue(session.trimHistoryToRecent(keep = 120))
        session.ensureFullHistory { full }

        session.update { it.copy(title = "第一次写失败") }
        runCatching { session.flush() }
        assertTrue(store.writes.isEmpty())

        // 重试：基线没被半途改写，仍然以全量为差异基准
        session.flush()
        assertEquals(1, store.writes.size)
        assertEquals(200, store.writes.single().first?.messageNodes?.size)
        assertEquals("第一次写失败", store.persisted!!.title)
    }
}
