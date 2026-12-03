package me.rerere.rikkahub.data.sync.importer

import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonObject
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.time.Instant as KotlinInstant
import kotlin.uuid.Uuid

class CherryStudioConversationImporterTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun `maps topics roles timestamps models and multi part blocks`() = runBlocking {
        val file = writeExport(
            """
            {
              "assistants": [
                {"id": "assistant-1", "name": "Research Bot", "model": {"id": "gpt-4o", "name": "GPT-4o"}}
              ],
              "topics": [
                {
                  "id": "topic-1",
                  "assistantId": "assistant-1",
                  "name": "Quarterly plan",
                  "createdAt": "2025-01-02T03:04:05.000Z",
                  "updatedAt": "2025-01-02T03:10:00.000Z",
                  "messages": [
                    {"id": "m-system", "role": "system", "content": "Use metric units"},
                    {
                      "id": "m-user",
                      "role": "user",
                      "createdAt": "2025-01-02T03:05:00.000Z",
                      "content": "Summarize the launch plan"
                    },
                    {
                      "id": "m-assistant",
                      "role": "assistant",
                      "createdAt": "2025-01-02T03:06:00.000Z",
                      "model": {"id": "gpt-4o", "name": "GPT-4o"},
                      "usage": {"prompt_tokens": 12, "completion_tokens": 34, "total_tokens": 46},
                      "blocks": [
                        {"type": "thinking", "content": "Consider the budget"},
                        {"type": "text", "content": "Launch in Q2."},
                        {"type": "image", "url": "file:///cherry/image.png"},
                        {
                          "type": "tool",
                          "toolName": "search",
                          "arguments": {"q": "launch"},
                          "response": {"hits": 1}
                        }
                      ]
                    }
                  ]
                }
              ]
            }
            """.trimIndent(),
        )

        var imported: Conversation? = null
        val result = CherryStudioConversationImporter.importStreaming(
            file = file,
            assistantId = ASSISTANT_ID,
            onConversation = { imported = it },
        )

        assertEquals(0, result.skippedEmptyConversations)
        assertEquals(1, result.importedConversations)
        val conversation = requireNotNull(imported)
        assertEquals("Quarterly plan", conversation.title)
        assertEquals("Use metric units", conversation.customSystemPrompt)
        assertEquals(2, conversation.messageNodes.size)
        assertEquals(MessageRole.USER, conversation.messageNodes[0].currentMessage.role)
        assertEquals(
            "Summarize the launch plan",
            (conversation.messageNodes[0].currentMessage.parts.single() as UIMessagePart.Text).text,
        )
        assertEquals(
            localDateTimeOf("2025-01-02T03:05:00.000Z"),
            conversation.messageNodes[0].currentMessage.createdAt,
        )
        assertEquals(Instant.parse("2025-01-02T03:04:05.000Z"), conversation.createAt)
        assertEquals(Instant.parse("2025-01-02T03:10:00.000Z"), conversation.updateAt)

        val assistant = conversation.messageNodes[1].currentMessage
        assertEquals(MessageRole.ASSISTANT, assistant.role)
        assertEquals(4, assistant.parts.size)
        assertTrue(assistant.parts[0] is UIMessagePart.Reasoning)
        assertEquals("Consider the budget", (assistant.parts[0] as UIMessagePart.Reasoning).reasoning)
        assertEquals("Launch in Q2.", (assistant.parts[1] as UIMessagePart.Text).text)
        assertEquals("file:///cherry/image.png", (assistant.parts[2] as UIMessagePart.Image).url)
        val tool = assistant.parts[3] as UIMessagePart.Tool
        assertEquals("search", tool.toolName)
        assertTrue(tool.input.contains("\"q\""))
        assertTrue((tool.output.single() as UIMessagePart.Text).text.contains("hits"))

        assertEquals("gpt-4o", assistant.modelSnapshot?.modelId)
        assertEquals("GPT-4o", assistant.modelSnapshot?.displayName)
        assertEquals(46, assistant.usage?.totalTokens)
        assertEquals(12, assistant.usage?.promptTokens)
    }

    @Test
    fun `orders flat messages by time and keeps topic timestamps`() = runBlocking {
        val file = writeExport(
            """
            {
              "topics": [{
                "id": "topic-2",
                "name": "Ordering",
                "createdAt": 1700000000000,
                "updatedAt": 1700000009000,
                "messages": []
              }],
              "messages": [
                {
                  "id": "late",
                  "topicId": "topic-2",
                  "role": "assistant",
                  "createdAt": 1700000003000,
                  "content": "third"
                },
                {
                  "id": "early",
                  "topicId": "topic-2",
                  "role": "user",
                  "createdAt": 1700000001000,
                  "content": "first"
                },
                {
                  "id": "middle",
                  "topicId": "topic-2",
                  "role": "assistant",
                  "createdAt": 1700000002000,
                  "content": "second"
                }
              ]
            }
            """.trimIndent(),
        )

        var imported: Conversation? = null
        val result = CherryStudioConversationImporter.importStreaming(
            file = file,
            assistantId = ASSISTANT_ID,
            onConversation = { imported = it },
        )

        assertEquals(1, result.importedConversations)
        val conversation = requireNotNull(imported)
        assertEquals(
            listOf("first", "second", "third"),
            conversation.messageNodes.map { (it.currentMessage.parts.single() as UIMessagePart.Text).text },
        )
        assertEquals(
            listOf(MessageRole.USER, MessageRole.ASSISTANT, MessageRole.ASSISTANT),
            conversation.messageNodes.map { it.role },
        )
        assertEquals(Instant.ofEpochMilli(1700000000000), conversation.createAt)
        assertEquals(Instant.ofEpochMilli(1700000009000), conversation.updateAt)
        assertEquals(localDateTimeOfMillis(1700000001000), conversation.messageNodes[0].currentMessage.createdAt)
    }

    @Test
    fun `repeated import and repeated topics stay idempotent`() = runBlocking {
        val file = writeExport(
            """
            {
              "topics": [
                {
                  "id": "dup",
                  "name": "First copy",
                  "createdAt": 1700000000000,
                  "messages": [{"id": "a", "role": "user", "createdAt": 1700000001000, "content": "one"}]
                },
                {
                  "id": "dup",
                  "name": "Second copy",
                  "createdAt": 1700000000000,
                  "messages": [{"id": "b", "role": "user", "createdAt": 1700000002000, "content": "two"}]
                }
              ]
            }
            """.trimIndent(),
        )

        val firstRunIds = mutableSetOf<Uuid>()
        val importedTexts = mutableListOf<String>()
        val firstRun = CherryStudioConversationImporter.importStreaming(
            file = file,
            assistantId = ASSISTANT_ID,
            shouldImportConversation = { id -> firstRunIds.add(id) },
            onConversation = { conversation ->
                val parts = conversation.messageNodes.single().currentMessage.parts
                importedTexts += (parts.single() as UIMessagePart.Text).text
            },
        )
        assertEquals(1, firstRun.importedConversations)
        assertEquals(1, firstRun.skippedDuplicateConversations)
        assertEquals(listOf("one"), importedTexts)
        assertEquals(1, firstRunIds.size)

        val stored = firstRunIds.toMutableSet()
        val secondRun = CherryStudioConversationImporter.importStreaming(
            file = file,
            assistantId = ASSISTANT_ID,
            shouldImportConversation = { id -> stored.add(id) },
            onConversation = {},
        )
        assertEquals(0, secondRun.importedConversations)
        assertEquals(1, secondRun.skippedExistingConversations)
        assertEquals(1, secondRun.skippedDuplicateConversations)

        val parsed = CherryStudioConversationImporter.parseConversations(
            root = readJson(file),
            assistantId = ASSISTANT_ID,
        )
        assertEquals(2, parsed.size)
        assertEquals(parsed[0].conversation.id, parsed[1].conversation.id)
        assertEquals(firstRunIds.single(), parsed[0].conversation.id)
    }

    @Test
    fun `degrades unknown roles instead of dropping their content`() = runBlocking {
        val file = writeExport(
            """
            {
              "topics": [{
                "id": "roles",
                "messages": [
                  {"id": "unknown", "role": "oracle", "createdAt": 1000, "content": "keep me"},
                  {"id": "blank", "role": "user", "createdAt": 2000, "content": "   "}
                ]
              }]
            }
            """.trimIndent(),
        )

        var imported: Conversation? = null
        val result = CherryStudioConversationImporter.importStreaming(
            file = file,
            assistantId = ASSISTANT_ID,
            onConversation = { imported = it },
        )

        assertEquals(1, result.importedConversations)
        assertEquals(1, result.unknownRoleMessages)
        assertEquals(1, result.skippedMessages)
        val conversation = requireNotNull(imported)
        assertEquals(1, conversation.messageNodes.size)
        val message = conversation.messageNodes.single().currentMessage
        assertEquals(MessageRole.USER, message.role)
        assertEquals("keep me", (message.parts.single() as UIMessagePart.Text).text)
    }

    @Test
    fun `empty and damaged json return a reason instead of throwing`() = runBlocking {
        val emptyFile = temporary.newFile("empty.json").apply { writeBytes(ByteArray(0)) }
        val emptyResult = CherryStudioConversationImporter.importStreaming(
            file = emptyFile,
            assistantId = ASSISTANT_ID,
            onConversation = {},
        )
        assertEquals(0, emptyResult.importedConversations)
        assertNotNull(emptyResult.invalidReason)

        val damagedResult = CherryStudioConversationImporter.importStreaming(
            file = writeExport("""{"topics": ["""),
            assistantId = ASSISTANT_ID,
            onConversation = {},
        )
        assertEquals(0, damagedResult.importedConversations)
        assertNotNull(damagedResult.invalidReason)

        val noTopics = CherryStudioConversationImporter.importStreaming(
            file = writeExport("{}"),
            assistantId = ASSISTANT_ID,
            onConversation = {},
        )
        assertEquals(0, noTopics.importedConversations)
        assertNull(noTopics.invalidReason)

        val emptyTopic = CherryStudioConversationImporter.importStreaming(
            file = writeExport("""{"topics": [{"id": "empty-topic", "name": "Empty"}]}"""),
            assistantId = ASSISTANT_ID,
            onConversation = {},
        )
        assertEquals(0, emptyTopic.importedConversations)
        assertEquals(1, emptyTopic.skippedEmptyConversations)
        assertNull(emptyTopic.invalidReason)
    }

    @Test
    fun `reads topics inside a cherry studio backup zip`() = runBlocking {
        val backup = temporary.newFile("cherry-studio.zip")
        ZipOutputStream(backup.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("data.json"))
            zip.write(
                """
                {
                  "localStorage": {
                    "persist:cherry-studio": "{\"assistants\":[{\"id\":\"a1\",\"name\":\"Zip Bot\"}]}"
                  },
                  "indexedDB": {
                    "topics": [{
                      "id": "zip-topic",
                      "assistantId": "a1",
                      "messages": [{
                        "id": "z1",
                        "role": "user",
                        "createdAt": "2025-02-01T00:00:00.000Z",
                        "content": "from zip"
                      }]
                    }]
                  }
                }
                """.trimIndent().encodeToByteArray(),
            )
            zip.closeEntry()
        }

        var imported: Conversation? = null
        val result = CherryStudioConversationImporter.importStreaming(
            file = backup,
            assistantId = ASSISTANT_ID,
            onConversation = { imported = it },
        )

        assertEquals(1, result.importedConversations)
        val conversation = requireNotNull(imported)
        assertEquals("Zip Bot", conversation.title)
        assertEquals(
            "from zip",
            (conversation.messageNodes.single().currentMessage.parts.single() as UIMessagePart.Text).text,
        )
    }

    @Test
    fun `falls back to assistant model and first user text when fields are missing`() = runBlocking {
        val file = writeExport(
            """
            {
              "assistants": [
                {"id": "a1", "name": "Bot", "model": {"id": "claude-3", "name": "Claude 3"}}
              ],
              "topics": [
                {
                  "id": "t1",
                  "assistantId": "a1",
                  "messages": [{"id": "u1", "role": "user", "createdAt": 1700000001000, "content": "first topic text"}]
                },
                {
                  "id": "t2",
                  "messages": [{"id": "u2", "role": "user", "createdAt": 1700000002000, "content": "second topic text"}]
                }
              ]
            }
            """.trimIndent(),
        )

        val conversations = mutableListOf<Conversation>()
        val result = CherryStudioConversationImporter.importStreaming(
            file = file,
            assistantId = ASSISTANT_ID,
            onConversation = { conversations += it },
        )

        assertEquals(2, result.importedConversations)
        assertEquals(listOf("Bot", "second topic text"), conversations.map { it.title })
        assertEquals("claude-3", conversations[0].messageNodes.single().currentMessage.modelSnapshot?.modelId)
        assertNull(conversations[1].messageNodes.single().currentMessage.modelSnapshot)
    }

    @Test
    fun `resolves model ids through the supplied resolver`() = runBlocking {
        val file = writeExport(
            """
            {
              "topics": [{
                "id": "resolver",
                "messages": [{
                  "id": "m1",
                  "role": "assistant",
                  "createdAt": 1700000001000,
                  "content": "answer",
                  "model": {"id": "gpt-4o", "name": "GPT-4o"}
                }]
              }]
            }
            """.trimIndent(),
        )

        val resolvedModelId = Uuid.random()
        var imported: Conversation? = null
        CherryStudioConversationImporter.importStreaming(
            file = file,
            assistantId = ASSISTANT_ID,
            resolveModelId = { modelId, _ -> if (modelId == "gpt-4o") resolvedModelId else null },
            onConversation = { imported = it },
        )

        assertEquals(
            resolvedModelId,
            requireNotNull(imported).messageNodes.single().currentMessage.modelId,
        )
    }

    private fun writeExport(json: String): File {
        val file = temporary.newFile("cherry-${System.nanoTime()}.json")
        file.writeText(json, Charsets.UTF_8)
        return file
    }

    private fun readJson(file: File): JsonObject =
        JsonInstant.parseToJsonElement(file.readText(Charsets.UTF_8)) as JsonObject

    private fun localDateTimeOf(iso: String) = localDateTimeOfMillis(Instant.parse(iso).toEpochMilli())

    private fun localDateTimeOfMillis(millis: Long) = KotlinInstant.fromEpochMilliseconds(millis)
        .toLocalDateTime(TimeZone.currentSystemDefault())

    private companion object {
        val ASSISTANT_ID: Uuid = Uuid.parse("00000000-0000-0000-0000-00000000a55a")
    }
}
