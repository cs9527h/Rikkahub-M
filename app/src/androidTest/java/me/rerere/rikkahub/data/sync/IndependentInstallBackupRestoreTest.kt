package me.rerere.rikkahub.data.sync

import android.content.Context
import android.content.ContextWrapper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import me.rerere.rikkahub.data.db.entity.ConversationEntity
import me.rerere.rikkahub.data.db.entity.MessageNodeEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.net.URI
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.uuid.Uuid

/** One Android instance with independent private roots; not proof on two physical phones. */
@RunWith(AndroidJUnit4::class)
class IndependentInstallBackupRestoreTest {
    @Test
    fun productionExportRestoresIntoIndependentSeededStorageAfterSourceIsGone() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val root = Files.createTempDirectory(app.cacheDir.toPath(), "rm046-transfer-").toFile()
        val source = InstallFixture(app, File(root, "source"))
        val target = InstallFixture(app, File(root, "target"))
        try {
            val expectedChat = seed(source, "Exported chat", "Exported synthetic transcript", 12)
            val targetSeed = seed(target, "Existing target chat", "Existing synthetic transcript", 3)
            val unrelated = File(target.context.filesDir, "upload/local-only.txt").apply { writeText("Target-only bytes") }
            val expectedAttachmentDigest = digest(source.attachment)
            val targetDigest = digest(target.attachment)

            val archive = source.manager.createBackup(includeDatabase = true, includeFiles = true, includeCredentials = false)
            val transfer = File(root, "transfer").apply { mkdirs() }
            val received = archive.copyTo(File(transfer, "received.zip"))
            assertEquals(digest(archive), digest(received))
            val corrupt = received.copyTo(File(transfer, "truncated.zip"))
            RandomAccessFile(corrupt, "rw").use { it.setLength(it.length() / 2) }

            assertTrue(runCatching {
                corrupt.inputStream().use { target.manager.stageRestoreFromStream(it, true, true) }
            }.isFailure)
            assertFalse(target.pendingRestore.exists())
            assertTargetSeed(target, targetSeed, targetDigest)

            received.inputStream().use { target.manager.stageRestoreFromStream(it, true, true) }
            assertTrue(target.pendingRestore.isDirectory)
            assertTargetSeed(target, targetSeed, targetDigest)

            // Neither source storage nor the transferred ZIP remains available to the startup apply.
            source.close()
            assertTrue(source.root.deleteRecursively())
            assertTrue(transfer.deleteRecursively())
            target.closeDatabase()
            assertTrue(target.applyPending())
            assertFalse(target.pendingRestore.exists())
            assertFalse(target.applyPending())

            target.reopenDatabase()
            assertEquals(null, target.db.conversationDao().getConversationById(targetSeed.conversationId))
            assertChat(target, expectedChat)
            val restartedSettings = target.readSettings()
            val restoredSettings = withTimeout(10_000) { restartedSettings.awaitLoaded() }
            val persona = restoredSettings.assistants.single { it.id == expectedChat.assistant.id }
            assertEquals(expectedChat.assistant.id, restoredSettings.assistantId)
            assertEquals(expectedChat.assistant.systemPrompt, persona.systemPrompt)
            assertEquals(
                target.attachment.canonicalFile,
                File(URI((persona.avatar as Avatar.Image).url)).canonicalFile,
            )
            assertEquals(persona.avatar, restoredSettings.displaySetting.userAvatar)
            assertEquals(12, restartedSettings.launchCountFlow.first())
            assertEquals(expectedAttachmentDigest, digest(target.attachment))
            assertEquals("Target-only bytes", unrelated.readText())
        } finally {
            source.close()
            target.close()
            root.deleteRecursively()
        }
    }

    private suspend fun seed(fixture: InstallFixture, title: String, text: String, launches: Int): Seed {
        fixture.attachment.parentFile!!.mkdirs()
        fixture.attachment.writeText("Dummy attachment for $title")
        val avatar = Avatar.Image(fixture.attachment.toURI().toASCIIString())
        val assistant = Assistant(name = title, systemPrompt = "Persona fixture: $title", avatar = avatar)
        withTimeout(10_000) { fixture.settings.awaitLoaded() }
        fixture.settings.update { current ->
            current.copy(
                assistants = listOf(assistant),
                assistantId = assistant.id,
                displaySetting = current.displaySetting.copy(userAvatar = avatar),
            )
        }
        fixture.settings.setLaunchCount(launches)
        val chatId = Uuid.random().toString()
        fixture.db.conversationDao().insert(ConversationEntity(
            id = chatId,
            assistantId = assistant.id.toString(),
            title = title,
            nodes = "[]",
            createAt = 1_700_000_000_000,
            updateAt = 1_700_000_001_000,
            chatSuggestions = "[]",
            isPinned = true,
        ))
        val message = UIMessage.user(text)
        fixture.db.messageNodeDao().insert(MessageNodeEntity(
            id = Uuid.random().toString(),
            conversationId = chatId,
            nodeIndex = 0,
            messages = JsonInstant.encodeToString(listOf(message)),
            selectIndex = 0,
        ))
        return Seed(chatId, title, assistant, message.id, text)
    }

    private suspend fun assertTargetSeed(target: InstallFixture, seed: Seed, attachmentDigest: String) {
        assertChat(target, seed)
        val persisted = target.readSettings()
        assertEquals(seed.assistant.id, withTimeout(10_000) { persisted.awaitLoaded() }.assistantId)
        assertEquals(3, persisted.launchCountFlow.first())
        assertEquals(attachmentDigest, digest(target.attachment))
    }

    private suspend fun assertChat(fixture: InstallFixture, seed: Seed) {
        val chat = fixture.db.conversationDao().getConversationById(seed.conversationId)
        assertNotNull(chat)
        assertEquals(seed.title, chat!!.title)
        assertEquals(seed.assistant.id.toString(), chat.assistantId)
        assertTrue(chat.isPinned)
        val node = fixture.db.messageNodeDao().getNodesOfConversation(seed.conversationId).single()
        val message = JsonInstant.decodeFromString<List<UIMessage>>(node.messages)[node.selectIndex]
        assertEquals(seed.messageId, message.id)
        assertEquals(seed.message, message.toText())
    }

    private fun digest(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    private data class Seed(
        val conversationId: String,
        val title: String,
        val assistant: Assistant,
        val messageId: Uuid,
        val message: String,
    )

    private class InstallFixture(app: Context, val root: File) {
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir() = File(root, "files").apply { mkdirs() }
            override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
            override fun getNoBackupFilesDir() = File(root, "no-backup").apply { mkdirs() }
            override fun getDatabasePath(name: String): File =
                if (File(name).isAbsolute) File(name)
                else File(root, "databases/$name").also { it.parentFile!!.mkdirs() }
        }
        private val job = SupervisorJob()
        private val scope = CoroutineScope(job + Dispatchers.IO)
        private val preferences = PreferenceDataStoreFactory.create(scope = scope) {
            File(root, "fixture.preferences_pb")
        }
        var openDatabase: AppDatabase? = AppDatabaseFactory.create(context)
            private set
        val db get() = checkNotNull(openDatabase)
        val settings = readSettings()
        val manager = BackupManager(context, db, settings, JsonInstant)
        val attachment = File(context.filesDir, "upload/fixture-avatar.png")
        val pendingRestore = File(context.noBackupFilesDir, "backup-restore/pending")

        fun readSettings() = SettingsStore(preferences, scope)
        fun closeDatabase() { openDatabase?.close(); openDatabase = null }
        fun reopenDatabase() { openDatabase = AppDatabaseFactory.create(context) }

        suspend fun applyPending(): Boolean = BackupManager.applyPendingRestore(context, JsonInstant) { settings, count ->
            SettingsStore.restoreBeforeInitialization(preferences, settings, count)
        }

        suspend fun close() {
            closeDatabase()
            job.cancelAndJoin()
        }
    }
}
