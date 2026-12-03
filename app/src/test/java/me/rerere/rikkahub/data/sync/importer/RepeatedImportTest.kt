package me.rerere.rikkahub.data.sync.importer

import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.model.Conversation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.uuid.Uuid

/**
 * RM-048：同一份第三方数据导入两次，不产生重复会话或重复消息。
 *
 * 四个来源里 RikkaHub 走的是整库备份恢复（不是这个目录），这里覆盖 Chatbox、Cherry Studio、DeepSeek。
 * 落库用内存里的 [Store] 代替，重复导入的判定走与 BackupVM 相同的回调链路
 * （`shouldImportConversation` 查存在性，`onConversation` 写入）。
 */
class RepeatedImportTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val assistantId = Uuid.random()

    private class Store {
        val conversations = LinkedHashMap<Uuid, Conversation>()
        var writes = 0

        fun exists(id: Uuid): Boolean = conversations.containsKey(id)

        fun put(conversation: Conversation) {
            writes++
            conversations.putIfAbsent(conversation.id, conversation)
        }

        val nodeIds: List<Uuid> get() = conversations.values.flatMap { it.messageNodes }.map { it.id }
        val messageIds: List<Uuid> get() =
            conversations.values.flatMap { it.messageNodes }.flatMap { it.messages }.map { it.id }
    }

    // ---------------------------------------------------------------------------------------------
    // Chatbox
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `chatbox archive imported twice adds no duplicate conversation or message`() = runBlocking {
        val archive = chatboxArchive()
        val store = Store()

        val first = ChatboxImporter.importStreaming(
            file = archive,
            assistantId = assistantId,
            providers = emptyList(),
            shouldImportConversation = { id -> !store.exists(id) },
            onConversation = { conversation -> store.put(conversation) },
        )
        val afterFirst = store.conversations.keys.toList()
        val firstWrites = store.writes

        val second = ChatboxImporter.importStreaming(
            file = archive,
            assistantId = assistantId,
            providers = emptyList(),
            shouldImportConversation = { id -> !store.exists(id) },
            onConversation = { conversation -> store.put(conversation) },
        )

        assertEquals(2, first.parsedConversations)
        assertEquals(0, second.parsedConversations)
        assertEquals(firstWrites, store.writes)
        assertEquals(2, store.conversations.size)
        assertEquals(afterFirst, store.conversations.keys.toList())
        assertEquals(store.nodeIds.size, store.nodeIds.distinct().size)
        assertEquals(store.messageIds.size, store.messageIds.distinct().size)
    }

    @Test
    fun `chatbox archive listing the same session twice imports it once`() = runBlocking {
        val session = """
            {"id":"dup","messages":[
              {"id":"m1","role":"user","contentParts":[{"type":"text","text":"Synthetic question"}]},
              {"id":"m2","role":"assistant","contentParts":[{"type":"text","text":"Synthetic answer"}]}
            ]}
        """.trimIndent()
        val archive = zipOf(
            "manifest.json" to """
                {
                  "format":"chatbox-backup", "formatVersion":2,
                  "sessions":[
                    {"id":"dup","path":"sessions/dup/session.json"},
                    {"id":"dup","path":"sessions/dup-copy/session.json"}
                  ]
                }
            """.trimIndent().toByteArray(),
            "sessions/dup/session.json" to session.toByteArray(),
            "sessions/dup-copy/session.json" to session.toByteArray(),
        )
        val store = Store()

        val result = ChatboxImporter.importStreaming(
            file = archive,
            assistantId = assistantId,
            providers = emptyList(),
            shouldImportConversation = { id -> !store.exists(id) },
            onConversation = { conversation -> store.put(conversation) },
        )

        assertEquals(1, result.parsedConversations)
        assertEquals(1, result.skippedSessions)
        assertEquals(1, store.conversations.size)
        assertEquals(store.messageIds.size, store.messageIds.distinct().size)
    }

    @Test
    fun `cancelling a chatbox import stops it from writing the remaining sessions`() = runBlocking {
        val archive = chatboxArchive()
        val store = Store()

        val importJob = launch {
            ChatboxImporter.importStreaming(
                file = archive,
                assistantId = assistantId,
                providers = emptyList(),
                shouldImportConversation = { id -> !store.exists(id) },
                onConversation = { conversation ->
                    store.put(conversation)
                    // A synchronous callback can return even after cancelling its caller.
                    currentCoroutineContext().cancel()
                },
            )
        }
        importJob.join()

        assertTrue(importJob.isCancelled)
        assertEquals(1, store.writes)
        assertEquals(1, store.conversations.size)
    }

    // ---------------------------------------------------------------------------------------------
    // Cherry Studio
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `cherry studio export imported twice adds no duplicate conversation or message`() = runBlocking {
        val export = cherryStudioExport()
        val store = Store()

        val first = CherryStudioConversationImporter.importStreaming(
            file = export,
            assistantId = assistantId,
            shouldImportConversation = { id -> !store.exists(id) },
            onConversation = { conversation -> store.put(conversation) },
        )
        val afterFirst = store.conversations.keys.toList()
        val firstWrites = store.writes

        val second = CherryStudioConversationImporter.importStreaming(
            file = export,
            assistantId = assistantId,
            shouldImportConversation = { id -> !store.exists(id) },
            onConversation = { conversation -> store.put(conversation) },
        )

        assertEquals(2, first.importedConversations)
        assertEquals(0, second.importedConversations)
        assertEquals(2, second.skippedExistingConversations)
        assertEquals(firstWrites, store.writes)
        assertEquals(2, store.conversations.size)
        assertEquals(afterFirst, store.conversations.keys.toList())
        assertEquals(store.nodeIds.size, store.nodeIds.distinct().size)
        assertEquals(store.messageIds.size, store.messageIds.distinct().size)
    }

    @Test
    fun `cancelling a cherry studio import stops it from writing the remaining topics`() = runBlocking {
        val export = cherryStudioExport()
        val store = Store()

        val importJob = launch {
            CherryStudioConversationImporter.importStreaming(
                file = export,
                assistantId = assistantId,
                onConversation = { conversation ->
                    store.put(conversation)
                    currentCoroutineContext().cancel()
                },
            )
        }
        importJob.join()

        assertTrue(importJob.isCancelled)
        assertEquals(1, store.writes)
        assertEquals(1, store.conversations.size)
    }

    // ---------------------------------------------------------------------------------------------
    // DeepSeek
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `deepseek export imported twice adds no duplicate conversation or message`() = runBlocking {
        val export = deepSeekArchive()
        val store = Store()

        val first = DeepSeekImporter.importStreaming(
            file = export,
            assistantId = assistantId,
            shouldImportConversation = { id -> !store.exists(id) },
            onConversation = { conversation -> store.put(conversation) },
        )
        val afterFirst = store.conversations.keys.toList()
        val firstWrites = store.writes

        val second = DeepSeekImporter.importStreaming(
            file = export,
            assistantId = assistantId,
            shouldImportConversation = { id -> !store.exists(id) },
            onConversation = { conversation -> store.put(conversation) },
        )

        assertEquals(DeepSeekImportResult(2, 0, 0, 0), first)
        assertEquals(DeepSeekImportResult(0, 2, 0, 0), second)
        assertEquals(firstWrites, store.writes)
        assertEquals(2, store.conversations.size)
        assertEquals(afterFirst, store.conversations.keys.toList())
        assertEquals(store.nodeIds.size, store.nodeIds.distinct().size)
        assertEquals(store.messageIds.size, store.messageIds.distinct().size)
    }

    // ---------------------------------------------------------------------------------------------
    // Fixtures
    // ---------------------------------------------------------------------------------------------

    private fun chatboxArchive(): File {
        fun session(id: String) = """
            {"id":"$id","messages":[
              {"id":"m1","role":"user","contentParts":[{"type":"text","text":"Synthetic question"}]},
              {"id":"m2","role":"assistant","contentParts":[{"type":"text","text":"Synthetic answer"}]}
            ]}
        """.trimIndent()
        return zipOf(
            "manifest.json" to """
                {
                  "format":"chatbox-backup", "formatVersion":2,
                  "sessions":[
                    {"id":"session-a","path":"sessions/a/session.json"},
                    {"id":"session-b","path":"sessions/b/session.json"}
                  ]
                }
            """.trimIndent().toByteArray(),
            "sessions/a/session.json" to session("session-a").toByteArray(),
            "sessions/b/session.json" to session("session-b").toByteArray(),
        )
    }

    private fun cherryStudioExport(): File {
        val file = File(temporary.newFolder("cherry"), "export.json")
        file.writeText(
            """
            {
              "topics": [
                {"id":"topic-a","name":"Synthetic A","messages":[
                  {"id":"a1","role":"user","content":"Synthetic question A"},
                  {"id":"a2","role":"assistant","content":"Synthetic answer A"}
                ]},
                {"id":"topic-b","name":"Synthetic B","messages":[
                  {"id":"b1","role":"user","content":"Synthetic question B"},
                  {"id":"b2","role":"assistant","content":"Synthetic answer B"}
                ]}
              ]
            }
            """.trimIndent(),
        )
        return file
    }

    private fun deepSeekArchive(): File {
        fun session(id: String, title: String) = """
            {"id":"$id","title":"$title","current_message_id":2,
             "inserted_at":"2026-11-14T05:55:54Z","updated_at":"2026-11-14T05:56:01Z",
             "messages":[
               {"id":1,"parent_id":null,"role":"USER","fragments":[{"type":"REQUEST","content":"Synthetic question"}]},
               {"id":2,"parent_id":1,"role":"ASSISTANT","fragments":[{"type":"RESPONSE","content":"Synthetic answer"}]}
             ]}
        """.trimIndent()
        return zipOf(
            "manifest.json" to """{"export_format_version":3}""".toByteArray(),
            "chat_sessions/a.json" to session("a", "Synthetic A").toByteArray(),
            "chat_sessions/b.json" to session("b", "Synthetic B").toByteArray(),
        )
    }

    private fun zipOf(vararg entries: Pair<String, ByteArray>): File {
        val file = temporary.newFile()
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (path, bytes) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }
}
