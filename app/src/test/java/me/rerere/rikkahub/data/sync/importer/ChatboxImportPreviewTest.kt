package me.rerere.rikkahub.data.sync.importer

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.model.Conversation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertNotNull
import kotlin.uuid.Uuid

/**
 * RM-023：导入前的只读预览、重复判定与按选择导入。
 *
 * 预览不写数据库、不落文件；这些用例只断言扫描结果与选择过滤，不涉及 UI。
 */
class ChatboxImportPreviewTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `preview reports sessions providers and images without importing anything`() = runBlocking {
        val backup = buildBackup()
        val preview = ChatboxImporter.preview(
            file = backup,
            existingProviders = emptyList(),
            conversationExists = { false },
        )

        assertEquals(2, preview.sessions.size)
        assertEquals(2, preview.providers.size)
        assertEquals(1, preview.imageResourceCount)
        assertEquals(0, preview.skippedSessions)
        assertTrue(preview.sessions.none { it.alreadyExists })

        val first = assertNotNull(preview.sessions.firstOrNull { it.title == "会话一" })
        assertEquals(3, first.messageCount)
        assertEquals(listOf("OpenAI", "DeepSeek"), preview.providers.map { it.name }.sorted())
        assertTrue(preview.providers.all { !it.alreadyExists })
        assertEquals(2, preview.importableSessions.size)
    }

    @Test
    fun `preview marks existing conversations and providers as duplicates`() = runBlocking {
        val backup = buildBackup()
        val initial = ChatboxImporter.preview(backup)
        val duplicateId = initial.sessions.first().conversationId

        val imported = mutableListOf<Conversation>()
        val importedProviders = ChatboxImporter.importStreaming(
            file = backup,
            assistantId = Uuid.random(),
            providers = emptyList(),
            onConversation = { imported += it },
        ).providers

        val preview = ChatboxImporter.preview(
            file = backup,
            existingProviders = importedProviders,
            conversationExists = { it == duplicateId },
        )

        assertTrue(preview.sessions.first { it.conversationId == duplicateId }.alreadyExists)
        assertTrue(preview.providers.all { it.alreadyExists })
        assertEquals(1, preview.importableSessions.size)
        assertTrue(preview.newProviders.isEmpty())
    }

    @Test
    fun `import applies conversation and provider selection`() = runBlocking {
        val backup = buildBackup()
        val preview = ChatboxImporter.preview(backup)
        val selectedId = preview.importableSessions.first().conversationId
        val selectedProviderId = preview.newProviders.first().id

        val imported = mutableListOf<Conversation>()
        val result = ChatboxImporter.importStreaming(
            file = backup,
            assistantId = Uuid.random(),
            providers = emptyList(),
            shouldImportConversation = { it == selectedId },
            shouldImportProvider = { it.id == selectedProviderId },
            onConversation = { imported += it },
        )

        assertEquals(1, imported.size)
        assertEquals(selectedId, imported.single().id)
        assertEquals(1, result.providers.size)
        assertEquals(selectedProviderId, result.providers.single().id)
    }

    @Test
    fun `import skips every item when selection is empty`() = runBlocking {
        val backup = buildBackup()
        val imported = mutableListOf<Conversation>()
        val result = ChatboxImporter.importStreaming(
            file = backup,
            assistantId = Uuid.random(),
            providers = emptyList(),
            shouldImportConversation = { false },
            shouldImportProvider = { false },
            onConversation = { imported += it },
        )

        assertTrue(imported.isEmpty())
        assertTrue(result.providers.isEmpty())
        assertEquals(0, result.parsedConversations)
        assertFalse(backup.readBytes().isEmpty())
    }

    private fun buildBackup(): File {
        val backup = temporaryFolder.newFile("chatbox-preview.zip")
        ZipOutputStream(backup.outputStream()).use { zip ->
            zip.writeEntry(
                "manifest.json",
                """
                {
                  "format": "chatbox-backup",
                  "formatVersion": 2,
                  "data": {"settings": {"path": "settings.json"}},
                  "sessions": [
                    {"id": "session-a", "path": "sessions/session-a/session.json",
                     "meta": {"name": "会话一", "createdAt": 1000}},
                    {"id": "session-b", "path": "sessions/session-b/session.json",
                     "meta": {"name": "会话二", "createdAt": 2000}}
                  ],
                  "resources": [{
                    "id": "resource-1",
                    "path": "sessions/session-a/resources/resource-1.png",
                    "mimeType": "image/png",
                    "kind": "image",
                    "originalStorageKeys": ["picture:test"]
                  }]
                }
                """.trimIndent().encodeToByteArray(),
            )
            zip.writeEntry(
                "settings.json",
                """
                {
                  "providers": {
                    "openai": {
                      "apiKey": "openai-key",
                      "models": [{"modelId": "gpt-preview", "nickname": "GPT Preview"}]
                    },
                    "deepseek": {
                      "apiKey": "deepseek-key",
                      "models": [{"modelId": "deepseek-preview", "nickname": "DeepSeek Preview"}]
                    }
                  }
                }
                """.trimIndent().encodeToByteArray(),
            )
            zip.writeEntry(
                "sessions/session-a/session.json",
                """
                {
                  "id": "session-a",
                  "settings": {"provider": "openai", "modelId": "gpt-preview"},
                  "messages": [
                    {"id": "a-u1", "role": "user", "timestamp": 1000,
                     "contentParts": [{"type": "text", "text": "hello"}]},
                    {"id": "a-a1", "role": "assistant", "timestamp": 2000,
                     "contentParts": [{"type": "text", "text": "hi"},
                                      {"type": "image", "storageKey": "picture:test"}]},
                    {"id": "a-u2", "role": "user", "timestamp": 3000,
                     "contentParts": [{"type": "text", "text": "again"}]}
                  ]
                }
                """.trimIndent().encodeToByteArray(),
            )
            zip.writeEntry(
                "sessions/session-a/resources/resource-1.png",
                byteArrayOf(1, 2, 3, 4),
            )
            zip.writeEntry(
                "sessions/session-b/session.json",
                """
                {
                  "id": "session-b",
                  "settings": {"provider": "deepseek", "modelId": "deepseek-preview"},
                  "messages": [
                    {"id": "b-u1", "role": "user", "timestamp": 4000,
                     "contentParts": [{"type": "text", "text": "second session"}]}
                  ]
                }
                """.trimIndent().encodeToByteArray(),
            )
        }
        return backup
    }

    private fun ZipOutputStream.writeEntry(path: String, bytes: ByteArray) {
        putNextEntry(ZipEntry(path))
        write(bytes)
        closeEntry()
    }
}
