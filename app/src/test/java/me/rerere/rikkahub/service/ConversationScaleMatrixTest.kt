package me.rerere.rikkahub.service

import kotlinx.coroutines.runBlocking
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.deleteMessage
import me.rerere.rikkahub.data.model.editMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * RM-002 的规模矩阵：100 / 1,000 / 10,000 / 20,000 节点，每种规模都走一遍
 * 发送、编辑、删除、重新生成、回退分支、导出、恢复（补齐全量后再裁剪）。
 *
 * 只覆盖会话层的内存与写入基线语义；Room 侧的「数据库一行不少」由
 * `MessageNodePagingTest`（androidTest，万行真库）验证。
 */
class ConversationScaleMatrixTest {

    private val sizes = listOf(100, 1_000, 10_000, 20_000)

    /** 100 条的会话装不满 120 的窗口，这种规模用半页窗口，保证裁剪真的发生 */
    private fun windowFor(size: Int) = if (size > 120) 120 else size / 2

    private fun conversation(id: Uuid, total: Int): Conversation =
        Conversation.ofId(id).updateCurrentMessages((0 until total).map { UIMessage.user("m$it") })

    /** 发送前必须补齐全量，窗口态直接追加不能落库 */
    @Test
    fun `appending to a window is refused instead of dropping older nodes`() = runBlocking {
        for (size in sizes) {
            val id = Uuid.random()
            val full = conversation(id, size)
            val store = FakeConversationStore(full)
            val session = ConversationSession(id, full, this, store, {})
            session.initialize(load = { full })
            assertTrue("size=$size", session.trimHistoryToRecent(keep = windowFor(size)))

            session.update {
                it.updateCurrentMessages(it.messageNodes.flatMap { node -> node.messages } + UIMessage.user("new"))
            }
            var refused = false
            try {
                session.flush()
            } catch (_: IllegalStateException) {
                refused = true
            }
            assertTrue("size=$size 窗口态不得落库", refused)
            assertTrue("size=$size 数据库未被改写", store.writes.isEmpty())
            assertEquals("size=$size", size, store.persisted!!.messageNodes.size)
        }
    }

    /** 编辑：补齐全量后改一条，差异基准是全量，数据库条数不变 */
    @Test
    fun `editing after a trim keeps the full baseline`() = runBlocking {
        for (size in sizes) {
            val id = Uuid.random()
            val full = conversation(id, size)
            val store = FakeConversationStore(full)
            val session = ConversationSession(id, full, this, store, {})
            session.initialize(load = { full })
            assertTrue("size=$size", session.trimHistoryToRecent(keep = windowFor(size)))

            session.ensureFullHistory { full }
            assertEquals("size=$size", size, session.retainedNodeCount)
            val target = session.state.value.messageNodes.last().messages.first().id
            session.update { it.editMessage(target, UIMessage.user("edited").parts) }
            session.flush()

            assertEquals("size=$size 差异基准必须是全量", size, store.writes.single().first?.messageNodes?.size)
            assertEquals("size=$size", size, store.persisted!!.messageNodes.size)
        }
    }

    /** 删除：补齐全量后删一条，数据库只少一条，不能因为窗口而少掉一整页 */
    @Test
    fun `deleting after a trim removes exactly one node`() = runBlocking {
        for (size in sizes) {
            val id = Uuid.random()
            val full = conversation(id, size)
            val store = FakeConversationStore(full)
            val session = ConversationSession(id, full, this, store, {})
            session.initialize(load = { full })
            assertTrue("size=$size", session.trimHistoryToRecent(keep = windowFor(size)))

            session.ensureFullHistory { full }
            val target = session.state.value.messageNodes.first().messages.first().id
            session.update { it.deleteMessage(target) ?: it }
            session.flush()

            assertEquals("size=$size", size, store.writes.single().first?.messageNodes?.size)
            assertEquals("size=$size", size - 1, store.persisted!!.messageNodes.size)
        }
    }

    /** 重新生成：替换最后一条消息的分支，节点数不变，旧回复作为兄弟分支保留在节点里 */
    @Test
    fun `regenerating keeps the node count and the full baseline`() = runBlocking {
        for (size in sizes) {
            val id = Uuid.random()
            val full = conversation(id, size)
            val store = FakeConversationStore(full)
            val session = ConversationSession(id, full, this, store, {})
            session.initialize(load = { full })
            assertTrue("size=$size", session.trimHistoryToRecent(keep = windowFor(size)))

            session.ensureFullHistory { full }
            val lastNode = session.state.value.messageNodes.last()
            val originalId = lastNode.messages.first().id
            session.update { current ->
                current.upsertMessage(lastNode.id, UIMessage.assistant("regenerated"))
            }
            session.flush()

            assertEquals("size=$size", size, store.persisted!!.messageNodes.size)
            assertNotNull("size=$size", store.persisted!!.getMessageNodeByMessageId(originalId))
        }
    }

    /** 回退到更早的分支：保留的节点数按回退点算，未保留的节点是真的被删掉 */
    @Test
    fun `rewinding to an earlier node trims the written history on purpose`() = runBlocking {
        for (size in sizes) {
            val id = Uuid.random()
            val full = conversation(id, size)
            val store = FakeConversationStore(full)
            val session = ConversationSession(id, full, this, store, {})
            session.initialize(load = { full })
            assertTrue("size=$size", session.trimHistoryToRecent(keep = windowFor(size)))

            session.ensureFullHistory { full }
            val keep = 10
            session.update { it.copy(messageNodes = it.messageNodes.take(keep)) }
            session.flush()

            assertEquals("size=$size", size, store.writes.single().first?.messageNodes?.size)
            assertEquals("size=$size", keep, store.persisted!!.messageNodes.size)
        }
    }

    /** 导出：导出走全量，裁剪后必须先补齐全量，不能导出 120 条窗口 */
    @Test
    fun `export reads the whole history after a trim`() = runBlocking {
        for (size in sizes) {
            val id = Uuid.random()
            val full = conversation(id, size)
            val store = FakeConversationStore(full)
            val session = ConversationSession(id, full, this, store, {})
            session.initialize(load = { full })
            assertTrue("size=$size", session.trimHistoryToRecent(keep = windowFor(size)))
            assertFalse("size=$size", session.state.value.historyComplete)

            session.ensureFullHistory { full }
            assertTrue("size=$size", session.state.value.historyComplete)
            assertEquals("size=$size", size, session.state.value.messageNodes.size)
            assertTrue("size=$size 导出不应写库", store.writes.isEmpty())
        }
    }

    /** 恢复：裁剪 → 补齐全量 → 再裁剪，两轮之后的窗口和基线都还是一页 */
    @Test
    fun `repeated trim and restore cycles stay at one page`() = runBlocking {
        for (size in sizes) {
            val id = Uuid.random()
            val full = conversation(id, size)
            val store = FakeConversationStore(full)
            val session = ConversationSession(id, full, this, store, {})
            session.initialize(load = { full })

            repeat(2) {
                assertTrue("size=$size", session.trimHistoryToRecent(keep = windowFor(size)))
                assertEquals("size=$size", windowFor(size), session.retainedNodeCount)
                assertEquals("size=$size", size - windowFor(size), session.state.value.historyStart)
                session.ensureFullHistory { full }
                assertEquals("size=$size", size, session.retainedNodeCount)
            }
            assertTrue("size=$size 裁剪不是写库", store.writes.isEmpty())
            assertEquals("size=$size", size, store.persisted!!.messageNodes.size)
        }
    }
}
