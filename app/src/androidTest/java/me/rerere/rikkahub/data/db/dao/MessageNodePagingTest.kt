package me.rerere.rikkahub.data.db.dao

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import me.rerere.rikkahub.data.db.entity.ConversationEntity
import me.rerere.rikkahub.data.db.entity.MessageNodeEntity
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.service.ConversationSession
import me.rerere.rikkahub.service.ConversationStore
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class MessageNodePagingTest {
    @Test
    fun latestAndOlderPagesAreContiguousWithoutDuplicates() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "rm-paging-test-${System.nanoTime()}"
        val db = AppDatabaseFactory.create(context, dbName)
        try {
            val conversationId = Uuid.random().toString()
            val now = System.currentTimeMillis()
            db.conversationDao().insert(
                ConversationEntity(
                    id = conversationId,
                    assistantId = "0950e2dc-9bd5-4801-afa3-aa887aa36b4e",
                    title = "paging",
                    nodes = "[]",
                    createAt = now,
                    updateAt = now,
                    chatSuggestions = "[]",
                    isPinned = false,
                )
            )
            val total = 301
            db.messageNodeDao().insertAll(
                (0 until total).map { i ->
                    MessageNodeEntity(
                        id = Uuid.random().toString(),
                        conversationId = conversationId,
                        nodeIndex = i,
                        messages = JsonInstant.encodeToString(
                            listOf(UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("m$i"))))
                        ),
                        selectIndex = 0,
                    )
                }
            )

            val latest = db.messageNodeDao().getLatestNodesOfConversation(conversationId, 120).asReversed()
            assertEquals(120, latest.size)
            assertEquals(181, latest.first().nodeIndex)
            assertEquals(300, latest.last().nodeIndex)

            val older = db.messageNodeDao()
                .getNodesBefore(conversationId, latest.first().nodeIndex, latest.first().id, 120)
                .asReversed()
            assertEquals(120, older.size)
            assertEquals(61, older.first().nodeIndex)
            assertEquals(180, older.last().nodeIndex)
            assertTrue((older.map { it.id }).intersect(latest.map { it.id }.toSet()).isEmpty())
        } finally {
            db.close()
            File(context.getDatabasePath(dbName).absolutePath).delete()
        }
    }

    @Test
    fun tenThousandNodesStayBoundedAndPageable() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "rm-paging-10k-${System.nanoTime()}"
        val db = AppDatabaseFactory.create(context, dbName)
        try {
            val conversationId = Uuid.random().toString()
            val now = System.currentTimeMillis()
            db.conversationDao().insert(
                ConversationEntity(
                    id = conversationId,
                    assistantId = "0950e2dc-9bd5-4801-afa3-aa887aa36b4e",
                    title = "paging-10k",
                    nodes = "[]",
                    createAt = now,
                    updateAt = now,
                    chatSuggestions = "[]",
                    isPinned = false,
                )
            )
            val total = 10_000
            (0 until total).chunked(500).forEach { chunk ->
                db.messageNodeDao().insertAll(
                    chunk.map { i ->
                        MessageNodeEntity(
                            id = Uuid.random().toString(),
                            conversationId = conversationId,
                            nodeIndex = i,
                            messages = JsonInstant.encodeToString(
                                listOf(UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("m$i"))))
                            ),
                            selectIndex = 0,
                        )
                    }
                )
            }

            val latest = db.messageNodeDao().getLatestNodesOfConversation(conversationId, 120).asReversed()
            assertEquals(120, latest.size)
            assertEquals(9_880, latest.first().nodeIndex)
            assertEquals(9_999, latest.last().nodeIndex)

            val older = db.messageNodeDao()
                .getNodesBefore(conversationId, latest.first().nodeIndex, latest.first().id, 120)
                .asReversed()
            assertEquals(120, older.size)
            assertEquals(9_760, older.first().nodeIndex)
            assertEquals(9_879, older.last().nodeIndex)
            assertTrue(older.map { it.id }.intersect(latest.map { it.id }.toSet()).isEmpty())
        } finally {
            db.close()
            File(context.getDatabasePath(dbName).absolutePath).delete()
        }
    }

    /**
     * 万节点会话被裁剪成窗口后：会话自己只留一页，数据库仍是一条不少。
     * 写入器一旦被调用就说明裁剪顺手写了库，直接判失败，不靠事后数节点兜底。
     */
    @Test
    fun trimmingTheWindowKeepsAllDatabaseNodesAndNeverWrites() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "rm-trim-test-${System.nanoTime()}"
        val db = AppDatabaseFactory.create(context, dbName)
        try {
            val conversationId = Uuid.random().toString()
            val now = System.currentTimeMillis()
            db.conversationDao().insert(
                ConversationEntity(
                    id = conversationId,
                    assistantId = "0950e2dc-9bd5-4801-afa3-aa887aa36b4e",
                    title = "trim-10k",
                    nodes = "[]",
                    createAt = now,
                    updateAt = now,
                    chatSuggestions = "[]",
                    isPinned = false,
                )
            )
            val total = 10_000
            (0 until total).chunked(500).forEach { chunk ->
                db.messageNodeDao().insertAll(
                    chunk.map { i ->
                        MessageNodeEntity(
                            id = Uuid.random().toString(),
                            conversationId = conversationId,
                            nodeIndex = i,
                            messages = JsonInstant.encodeToString(
                                listOf(UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("m$i"))))
                            ),
                            selectIndex = 0,
                        )
                    }
                )
            }

            val id = Uuid.parse(conversationId)
            val full = Conversation.ofId(id)
                .updateCurrentMessages((0 until total).map { UIMessage.user("m$it") })
            var writes = 0
            val store = object : ConversationStore {
                override suspend fun prepareWrite(): (Conversation) -> Conversation = { it }
                override suspend fun write(previous: Conversation?, current: Conversation) {
                    writes++
                }
            }
            val session = ConversationSession(id, full, this, store, {})
            session.initialize(load = { full })

            assertTrue(session.trimHistoryToRecent(keep = 120))
            assertEquals(120, session.state.value.messageNodes.size)
            assertEquals(9_880, session.state.value.historyStart)
            assertFalse(session.state.value.historyComplete)

            // 数据库：10,000 条原样都在，裁剪没有写库，也没有删除节点
            assertEquals(total, db.messageNodeDao().countNodesOfConversation(conversationId))
            assertEquals(9_880, db.messageNodeDao().getLatestNodesOfConversation(conversationId, 120).asReversed().first().nodeIndex)
            assertEquals(0, writes)
        } finally {
            db.close()
            File(context.getDatabasePath(dbName).absolutePath).delete()
        }
    }
}
