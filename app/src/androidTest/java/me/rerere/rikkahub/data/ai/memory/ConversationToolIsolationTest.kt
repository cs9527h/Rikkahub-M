package me.rerere.rikkahub.data.ai.memory

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.data.ai.tools.createConversationTools
import me.rerere.rikkahub.data.ai.tools.createMemoryConversationTools
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import me.rerere.rikkahub.data.db.fts.MessageFtsManager
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.FilesRepository
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class ConversationToolIsolationTest {
    @Test
    fun chatSearchOnlyReturnsConversationsOwnedByTheCurrentAssistant() = withRepository { repository ->
        val first = conversation("first fixture", "orchard apricot")
        val second = conversation("second fixture", "orchard nectarine")
        repository.insertConversation(first)
        repository.insertConversation(second)

        val firstTools = createConversationTools(repository, first.assistantId)
        val secondTools = createConversationTools(repository, second.assistantId)

        assertEquals(listOf(first.id.toString()), firstTools.search("orchard"))
        assertEquals(listOf(second.id.toString()), secondTools.search("orchard"))
        assertEquals(emptyList<String>(), firstTools.search("nectarine"))
        assertEquals(emptyList<String>(), secondTools.search("apricot"))
        assertEquals(emptyList<String>(), firstTools.search(""))
    }

    @Test
    fun memoryToolsCannotSearchOrReadOutsideTheirAssistantSet() = withRepository { repository ->
        val first = conversation("first fixture", "orchard apricot")
        val second = conversation("second fixture", "orchard nectarine")
        repository.insertConversation(first)
        repository.insertConversation(second)

        val firstTools = createMemoryConversationTools(repository, setOf(first.assistantId))
        val sharedTools = createMemoryConversationTools(repository, setOf(first.assistantId, second.assistantId))
        val emptyTools = createMemoryConversationTools(repository, emptySet())

        assertEquals(listOf(first.id.toString()), firstTools.search("orchard"))
        assertEquals(setOf(first.id.toString(), second.id.toString()), sharedTools.search("orchard").toSet())
        assertEquals(emptyList<String>(), emptyTools.search("orchard"))

        val own = firstTools.read(first.id).jsonObject.getValue("messages").jsonArray.single().jsonObject
        assertEquals("orchard apricot", own.getValue("text").jsonPrimitive.content)
        val outsideScope = readFailure(firstTools, second.id)
        assertEquals("conversation not found", outsideScope)
        assertEquals(outsideScope, readFailure(firstTools, Uuid.random()))
    }

    private fun conversation(title: String, message: String) = Conversation(
        assistantId = Uuid.random(),
        title = title,
        messageNodes = listOf(MessageNode.of(UIMessage.user(message))),
    )

    private suspend fun List<Tool>.search(query: String): List<String> =
        call("conversation_search", buildJsonObject { put("query", query) }).jsonArray.map { hit ->
            hit.jsonObject.getValue("conversation_id").jsonPrimitive.content
        }

    private suspend fun List<Tool>.read(conversationId: Uuid): JsonElement =
        call("conversation_read", buildJsonObject { put("conversation_id", conversationId.toString()) })

    private suspend fun readFailure(tools: List<Tool>, conversationId: Uuid): String? =
        try {
            tools.read(conversationId)
            null
        } catch (failure: IllegalStateException) {
            failure.message
        }

    private suspend fun List<Tool>.call(name: String, arguments: JsonElement): JsonElement {
        val result = single { it.name == name }.execute(arguments).single() as UIMessagePart.Text
        return Json.parseToJsonElement(result.text)
    }

    private fun withRepository(block: suspend (ConversationRepository) -> Unit) = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = Files.createTempDirectory(app.cacheDir.toPath(), "conversation-isolation-").toFile()
        val context = object : ContextWrapper(app) {
            override fun getFilesDir() = directory
        }
        val scope = AppScope()
        try {
            val database = AppDatabaseFactory.create(context, File(directory, "fixture.db").absolutePath)
            try {
                val repository = ConversationRepository(
                    conversationDAO = database.conversationDao(),
                    messageNodeDAO = database.messageNodeDao(),
                    favoriteDAO = database.favoriteDao(),
                    database = database,
                    filesManager = FilesManager(context, FilesRepository(database.managedFileDao()), scope),
                    messageFtsManager = MessageFtsManager(database),
                )
                block(repository)
            } finally {
                database.close()
            }
        } finally {
            scope.cancel()
            directory.deleteRecursively()
        }
    }
}
