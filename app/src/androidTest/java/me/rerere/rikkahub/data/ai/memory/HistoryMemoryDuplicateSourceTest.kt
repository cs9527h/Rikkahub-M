package me.rerere.rikkahub.data.ai.memory

import android.content.Context
import android.content.ContextWrapper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import me.rerere.ai.provider.ProviderManager
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import me.rerere.rikkahub.data.db.entity.HistoryMemoryCandidate
import me.rerere.rikkahub.data.db.entity.HistoryMemoryJob
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.MemoryRepository
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files

@RunWith(AndroidJUnit4::class)
class HistoryMemoryDuplicateSourceTest {
    @Test
    fun explicitDuplicateMergePreservesBothSourcesWithoutRepeatingTheFact() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = Files.createTempDirectory(app.cacheDir.toPath(), "history-duplicate-source-").toFile()
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir() = File(folder, "consent").apply { mkdirs() }
            override fun getCacheDir() = folder
        }
        val diskScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val settings = SettingsStore(
            PreferenceDataStoreFactory.create(scope = diskScope) { File(folder, "fixture.preferences_pb") },
            diskScope,
        )
        val db = AppDatabaseFactory.create(context, File(folder, "fixture.db").absolutePath)
        try {
            val scope = Assistant().id.toString()
            val dao = db.historyMemoryDao()
            val memory = MemoryRepository(db.memoryDao())
            val noNetwork = OkHttpClient.Builder().addInterceptor { error("Synthetic history fixture is local") }.build()
            val providers = ProviderManager(noNetwork, context) { _, _ -> error("No provider is needed") }
            val history = HistoryMemoryManager(context, db, settings, providers, memory)
            val job = HistoryMemoryJob(
                scope = scope, id = "fixture-job", deviceConsent = "fixture", modelId = "fixture",
                providerFingerprint = "fixture", sources = "[]", sourceCount = 0, status = "finished",
            )
            dao.put(job)
            fun candidate(suffix: String, date: String) = HistoryMemoryCandidate(
                jobId = job.id, key = "candidate-$suffix", scope = scope, category = "ongoing",
                subject = "项目", fact = "测试项目使用 Kotlin", evidence = "测试项目使用 Kotlin",
                conversationId = "00000000-0000-0000-0000-0000000000a$suffix",
                messageId = "00000000-0000-0000-0000-0000000000b$suffix", sourceTime = date,
            )
            val first = candidate("1", "2026-01-01T00:00:00Z")
            val second = candidate("2", "2026-02-01T00:00:00Z")
            val unrelated = candidate("3", "2026-03-01T00:00:00Z")
            dao.addCandidates(listOf(first, second, unrelated))
            history.resolve(scope, job.id, first.key, first.fact)
            val original = memory.getFiles(scope).single()

            // A different message from the same job is not a recovered write.
            history.resolve(scope, job.id, unrelated.key, unrelated.fact)
            assertEquals("duplicate", dao.candidatesOf(job.id).first().single { it.key == unrelated.key }.status)
            assertEquals(original.content, memory.getFiles(scope).single().content)

            // A real edit after showing the target must not be overwritten.
            memory.appendToFile(scope, original.path, "用户备注", original.version)
            val edited = memory.getFiles(scope).single()
            assertTrue(runCatching { history.resolve(scope, job.id, second.key, second.fact, original) }.isFailure)
            assertEquals("pending", dao.candidate(job.id, second.key)?.status)
            assertEquals(edited.content, memory.getFiles(scope).single().content)

            history.resolve(scope, job.id, second.key, second.fact, edited)
            val merged = memory.getFiles(scope).single()
            assertEquals(edited.displayBody, merged.displayBody)
            val anchors = merged.body.lineSequence().filter { it.startsWith("<!-- history-source ") }.toList()
            assertEquals(2, anchors.size)
            assertTrue(anchors.any { first.messageId in it && first.sourceTime in it })
            assertTrue(anchors.any { second.messageId in it && second.sourceTime in it })
            assertEquals("saved", dao.candidatesOf(job.id).first().single { it.key == second.key }.status)

            // Simulate retrying after writing the source but before saving the candidate status.
            dao.setStatus(job.id, second.key, "pending")
            history.resolve(scope, job.id, second.key, second.fact, edited)
            assertEquals("saved", dao.candidatesOf(job.id).first().single { it.key == second.key }.status)
            assertEquals(merged.content, memory.getFiles(scope).single().content)
        } finally {
            db.close()
            diskScope.coroutineContext[Job]?.cancelAndJoin()
            folder.deleteRecursively()
        }
        Unit
    }
}
