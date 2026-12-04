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
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import me.rerere.rikkahub.data.db.entity.ConversationEntity
import me.rerere.rikkahub.data.db.entity.MemoryScopeState
import me.rerere.rikkahub.data.db.entity.MessageNodeEntity
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.ConversationConfig
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.utils.JsonInstant
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import kotlin.uuid.Uuid

/** Real Room, real project history pipeline, synthetic in-process provider only. */
@RunWith(AndroidJUnit4::class)
class HistoryMemoryProjectSourceTest {
    @Test
    fun projectHistorySelectsAndRevalidatesPinnedSourcesThroughReview() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = Files.createTempDirectory(app.cacheDir.toPath(), "history-project-").toFile()
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir() = File(folder, "consent").apply { mkdirs() }
            override fun getCacheDir() = folder
        }
        val diskScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val settings = SettingsStore(PreferenceDataStoreFactory.create(scope = diskScope) {
            File(folder, "project.preferences_pb")
        }, diskScope)
        val db = AppDatabaseFactory.create(context, File(folder, "project.db").absolutePath)
        try {
            val x = Uuid.random()
            val y = Uuid.random()
            val removed = Uuid.random()
            for (id in listOf(x, y, removed)) {
                db.workspaceDao().upsert(WorkspaceEntity(
                    id.toString(), "Synthetic project", File(folder, id.toString()).absolutePath,
                    createdAt = 1000L, updatedAt = 1000L,
                ))
            }
            val assistant = Assistant(enableMemory = true, workspaceId = x, writeToProjectMemory = true)
            val pinnedParticipant = Assistant(enableMemory = true, workspaceId = y, writeToProjectMemory = true)
            val outsider = Assistant(enableMemory = true, workspaceId = x, writeToProjectMemory = false)
            val model = Model(modelId = "synthetic-project-history")
            val provider = ProviderSetting.OpenAI(name = "synthetic", models = listOf(model))
            withTimeout(10_000) { settings.awaitLoaded() }
            settings.update {
                it.copy(
                    assistants = listOf(assistant, pinnedParticipant, outsider), providers = listOf(provider),
                    memoryModelId = model.id,
                )
            }
            val fixture = FixtureProvider()
            val providers = ProviderManager(OkHttpClient(), context) { _, _ -> error("no credentials expected") }
            providers.registerProvider("openai", fixture)
            val memory = MemoryRepository(db.memoryDao())
            val history = HistoryMemoryManager(context, db, settings, providers, memory)
            val xScope = MemoryScopes.projectScope(x)
            val yScope = MemoryScopes.projectScope(y)
            val removedScope = MemoryScopes.projectScope(removed)

            fun pin(project: Uuid?) = JsonInstant.encodeToString(ConversationConfig(workspaceId = project))
            suspend fun entry(
                title: String,
                fact: String,
                config: String = "",
                owner: Assistant = assistant,
                revision: Long = 2000,
            ): String {
                val id = Uuid.random().toString()
                db.conversationDao().insert(
                    ConversationEntity(
                        id, owner.id.toString(), title, "[]", 1000, revision, "[]", false, config = config,
                    )
                )
                db.messageNodeDao().insertAll(listOf(MessageNodeEntity(
                    Uuid.random().toString(), id, 0, JsonInstant.encodeToString(listOf(UIMessage.user(fact))), 0,
                )))
                return id
            }
            val defaultFact = "合成默认场景采用铜版画"
            val pinnedFact = "合成固定场景采用水彩画"
            val sharedFact = "合成异默认场景采用素描画"
            val follows = entry("default X", defaultFact, revision = 1200)
            val pinned = entry("pinned X", pinnedFact, pin(x))
            val fromY = entry("pinned X with default Y", sharedFact, pin(x), pinnedParticipant)
            val other = entry("pinned Y", "合成别的工具箱包括鼓槌", pin(y))
            val private = entry("explicit null", "合成私人场景采用油画", pin(null))
            val deleted = entry("deleted pin", "合成已删场景采用喷绘", pin(removed))
            val malformed = entry("malformed pin", "合成损坏配置包含铜环", "{")
            val literalNull = entry("literal null is not the unpinned representation", "合成错误配置包含钢环", "null")
            val notContributor = entry("writes disabled", "合成未启用场景包含乐器", pin(x), outsider)
            db.workspaceDao().deleteById(removed.toString())

            val pickerX = history.sources(0, 2000, xScope)
            assertEquals(setOf(follows, pinned, fromY), pickerX.map { it.id }.toSet())
            assertEquals(listOf(other), history.sources(0, 2000, yScope).map { it.id })
            assertTrue(history.sources(0, 2000, removedScope).isEmpty())
            assertNull(history.prepareIncremental(removedScope, assistant))
            assertEquals(
                setOf(follows, pinned, other, private, deleted, malformed, literalNull),
                history.sources(0, 2000, assistant.id.toString()).map { it.id }.toSet(),
            )
            assertEquals(setOf(follows, pinned, fromY, other, private, deleted, malformed, literalNull, notContributor),
                history.sources(0, 2000).map { it.id }.toSet())
            assertEquals(setOf(follows, pinned, fromY), history.prepareIncremental(xScope, assistant)!!
                .sources.map { it.id }.toSet())

            val dao = db.historyMemoryDao()
            dao.putState(MemoryScopeState(xScope, lastOrganizedAt = 1500))
            assertEquals(setOf(pinned, fromY), history.prepareIncremental(xScope, assistant)!!.sources.map { it.id }.toSet())

            // Pin changes do not bump historyRevision: revisions alone cannot authorize the old project.
            val priorSelection = history.prepare(xScope, assistant, pickerX.filter { it.id == pinned })
            val priorRevision = db.conversationDao().historyRevision(pinned)
            db.conversationDao().updateConfig(pinned, pin(y), "[]", "[]", "")
            assertEquals(priorRevision, db.conversationDao().historyRevision(pinned))
            assertTrue(runCatching { history.persistConfirmedPlan(priorSelection) }.isFailure)
            assertNull(dao.job(xScope))
            val alreadyConfirmed = history.persistConfirmedPlan(history.prepare(
                xScope, assistant, pickerX.filter { it.id == follows || it.id == fromY },
            ))
            // Re-run a legacy confirmed job after one source moved. It must still process the other source.
            db.conversationDao().updateConfig(follows, pin(null), "[]", "[]", "")
            assertFalse(history.run(xScope, alreadyConfirmed.id, alreadyConfirmed.generation))
            assertEquals(listOf(sharedFact), fixture.sent)
            assertEquals(1, history.taskLog(alreadyConfirmed.id)!!.skippedSources)
            val review = history.candidates(alreadyConfirmed.id).first().single()
            assertEquals(fromY, review.conversationId)
            db.conversationDao().updateConfig(fromY, pin(y), "[]", "[]", "")
            assertTrue(runCatching { history.resolve(xScope, alreadyConfirmed.id, review.key, review.fact) }.isFailure)
            val bulk = history.saveSelected(xScope, setOf(review.key), HistoryMemoryManager.BulkMode.SAVE_SELECTED)
            assertEquals(1, bulk.failed)
            assertTrue(memory.getFiles(xScope).isEmpty())

            // Actual provider result exists, but moving its source during the call blocks persistence.
            db.conversationDao().updateConfig(pinned, pin(x), "[]", "[]", "")
            val movedDuring = history.persistConfirmedPlan(history.prepare(xScope, assistant, pickerX.filter { it.id == pinned }))
            fixture.onSend = { db.conversationDao().updateConfig(pinned, pin(y), "[]", "[]", "") }
            assertFalse(history.run(xScope, movedDuring.id, movedDuring.generation))
            assertEquals(listOf(sharedFact, pinnedFact), fixture.sent)
            assertTrue(history.candidates(movedDuring.id).first().isEmpty())
            val spent = history.taskLog(movedDuring.id)!!
            assertEquals(1, spent.skippedSources)
            assertTrue(spent.inputTokens > 0 && spent.outputTokens > 0)
            assertTrue(memory.getFiles(xScope).isEmpty())

            // A removed workspace is invalid for a queued historical job even if the assistant still points to it.
            fixture.onSend = {}
            val toBeDeleted = history.persistConfirmedPlan(history.prepare(
                yScope, assistant, history.sources(0, 2000, yScope).filter { it.id == other },
            ))
            db.workspaceDao().deleteById(y.toString())
            assertFalse(history.run(yScope, toBeDeleted.id, toBeDeleted.generation))
            assertEquals("failed", dao.job(yScope)?.status)
            assertEquals(listOf(sharedFact, pinnedFact), fixture.sent)
            assertTrue(history.candidates(toBeDeleted.id).first().isEmpty())
            assertTrue(memory.getFiles(yScope).isEmpty())
        } finally {
            diskScope.coroutineContext[Job]?.cancelAndJoin()
            db.close()
            folder.deleteRecursively()
        }
        Unit
    }

    private class FixtureProvider : Provider<ProviderSetting.OpenAI> {
        val sent = mutableListOf<String>()
        var onSend: suspend () -> Unit = {}

        override suspend fun listModels(providerSetting: ProviderSetting.OpenAI) = emptyList<Model>()

        override suspend fun generateText(
            providerSetting: ProviderSetting.OpenAI,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): TextGenerationResult {
            assertTrue(params.privateRequest && params.tools.isEmpty())
            val excerpt = Json.decodeFromString<List<String>>(messages.last().toText()).single()
            sent += excerpt
            onSend()
            val answer = buildJsonArray {
                add(buildJsonObject {
                    put("segment", 0)
                    put("category", "projects")
                    put("subject", "合成画材")
                    put("fact", excerpt)
                    put("evidence", excerpt)
                })
            }
            return TextGenerationResult("fixture", params.model.modelId, UIMessage.assistant(answer.toString()))
        }

        override suspend fun streamText(
            providerSetting: ProviderSetting.OpenAI,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ) = emptyFlow<StreamChunk>()
    }
}
