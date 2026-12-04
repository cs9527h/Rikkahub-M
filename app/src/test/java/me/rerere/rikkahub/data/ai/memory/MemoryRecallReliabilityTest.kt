package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class MemoryRecallReliabilityTest {
    @Test
    fun `mixed scripts and full width Latin use the same terms as indexed text`() = runBlocking {
        val repository = repository(note("workshop", "Ｔｉｔａｎ 石蜡", "浇铸前需要预热模具。"))
        assertEquals(setOf("titan", "石蜡"), recallTerms("Titan石蜡"))
        assertEquals(listOf("/topics/workshop.md"), repository.searchForRecall(SCOPE, "Titan石蜡").map { it.path })
    }

    @Test
    fun `a related note without the requested clock or price cannot answer`() = runBlocking {
        val repository = repository(note("kiln", "陶窑体验", "陶窑体验需要自带围裙。"))
        assertTrue(repository.searchForRecall(SCOPE, "陶窑体验几点开始").isEmpty())
        assertTrue(repository.searchForRecall(SCOPE, "陶窑体验多少钱").isEmpty())
        val priced = repository(note("kiln", "陶窑体验", "陶窑体验周六14:30开始，每人120元。"))
        assertEquals(1, priced.searchForRecall(SCOPE, "陶窑体验几点开始").size)
        assertEquals(1, priced.searchForRecall(SCOPE, "陶窑体验多少钱").size)
    }

    @Test
    fun `hybrid can surface a confident cross language result with no lexical overlap`() = runBlocking {
        val repository = repository(
            note("map", "旧地图", "这张地图保存在阁楼。"),
            note("plant", "盆栽", "迷迭香需要少浇水。"),
            note("deleted", "旧记录", "这份记录已经删除了。", deleted = true),
        )
        val query = "Where did I put the antique chart?"
        assertTrue(repository.searchForRecall(SCOPE, query).isEmpty())
        val embedding = EmbeddingProvider { texts ->
            assertEquals(3, texts.size)
            assertEquals(query, texts.first())
            assertFalse(texts.any { "已经删除" in it })
            listOf(floatArrayOf(1f, 0f), floatArrayOf(1f, 0f), floatArrayOf(0f, 1f))
        }
        val hybrid = repository.searchRecallWithDiagnostics(SCOPE, query, embeddingProvider = embedding)
        assertEquals(listOf("/topics/map.md"), hybrid.files.map { it.path })
        assertEquals(MemoryVectorIndex.VECTOR_STAGE, hybrid.decisions.single { it.outcome == RecallOutcome.RETURNED }.stage)
    }

    @Test
    fun `ambiguous vectors abstain and failure timeout and invalid vectors preserve keywords`() = runBlocking {
        val repository = repository(
            note("one", "Aurora", "Follow the red trail."),
            note("two", "Mercury", "Follow the blue trail."),
        )
        val query = "Aurora"
        val keywords = repository.searchRecallWithDiagnostics(SCOPE, query)
        assertTrue(keywords.files.isNotEmpty())
        for (provider in listOf<EmbeddingProvider>(
            EmbeddingProvider { throw IOException("offline") },
            EmbeddingProvider { awaitCancellation() },
            EmbeddingProvider { withTimeout(5) { awaitCancellation() } },
            EmbeddingProvider { listOf(floatArrayOf(Float.NaN)) },
            EmbeddingProvider { listOf(floatArrayOf(1f), floatArrayOf(1f), floatArrayOf(Float.NaN)) },
        )) {
            assertEquals(keywords, repository.searchRecallWithDiagnostics(SCOPE, query, embeddingProvider = provider))
        }
        val ambiguous = EmbeddingProvider { texts -> texts.map { floatArrayOf(1f) } }
        assertTrue(repository.searchRecallWithDiagnostics(SCOPE, "Unicorn", embeddingProvider = ambiguous).files.isEmpty())
    }

    @Test
    fun `turn cancellation reaches embedding and oversized scope never starts a request`() = runBlocking {
        val repository = repository(note("one", "Aurora", "Follow the red trail."))
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val provider = EmbeddingProvider {
            try {
                started.complete(Unit)
                awaitCancellation()
            } finally {
                stopped.complete(Unit)
            }
        }
        val recall = async { repository.searchRecallWithDiagnostics(SCOPE, "Aurora", embeddingProvider = provider) }
        started.await()
        recall.cancelAndJoin()
        assertTrue(recall.isCancelled && stopped.isCompleted)
        val large = repository(*Array(MemoryRepository.MAX_EMBEDDING_FILES + 1) { note("file-$it", "Aurora $it", "Trail $it") })
        val fallback = large.searchRecallWithDiagnostics(SCOPE, "Aurora", embeddingProvider = EmbeddingProvider {
            throw AssertionError("A bounded batch must not silently search an arbitrary subset")
        })
        assertTrue(fallback.files.isNotEmpty())
        assertEquals(MemoryRepository.MAX_EMBEDDING_FILES + 1, fallback.considered)
    }

    @Test
    fun `edits during an embedding request invalidate the old candidate`() = runBlocking {
        val vict = note("map", "旧地图", "这张地图保存在阁楼。")
        val dao = FakeMemoryDAO().apply { upsertFiles(listOf(vict)) }
        val repository = MemoryRepository(dao)
        val provider = EmbeddingProvider { texts ->
            dao.markDeleted(SCOPE, vict.path, 1L)
            texts.map { floatArrayOf(1f) }
        }
        val recalled = repository.searchRecallWithDiagnostics(SCOPE, "Where is the antique chart?", embeddingProvider = provider)
        assertTrue(recalled.files.isEmpty())
    }

    @Test
    fun `duplicate titles do not use up the candidate budget`() = runBlocking {
        val repository = repository(
            note("a", "Aurora summit", "Aurora summit notes from Monday."),
            note("b", "Aurora summit", "Aurora summit notes from Tuesday."),
            note("c", "Trail conditions", "Aurora summit travel notes."),
        )
        val recalled = repository.searchRecallWithDiagnostics(SCOPE, "Aurora summit", limit = 2)
        assertEquals(listOf("/topics/a.md", "/topics/c.md"), recalled.files.map { it.path })
    }

    private suspend fun repository(vararg notes: MemoryFileEntity): MemoryRepository =
        MemoryRepository(FakeMemoryDAO().apply { upsertFiles(notes.toList()) })

    private fun note(id: String, title: String, body: String, deleted: Boolean = false) = MemoryFileEntity(
        SCOPE, "/topics/$id.md", "---\ntitle: $title\n---\n\n- [stated] $body", 1_700_000_000_000L,
        deletedAt = if (deleted) 1 else 0,
    )

    private companion object {
        const val SCOPE = "reliability-tests"
    }
}
