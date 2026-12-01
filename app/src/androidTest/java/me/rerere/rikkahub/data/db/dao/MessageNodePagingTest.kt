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
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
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
}
