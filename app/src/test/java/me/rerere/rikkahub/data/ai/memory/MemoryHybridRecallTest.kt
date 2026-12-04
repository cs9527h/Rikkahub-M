package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-038：仓库召回的向量回退与混合接线。
 *
 * - [MemoryRepository.embeddingProvider] 为 null 时，召回结果与纯关键词路径一致（离线回退）；
 * - 注入本地确定性实现后，混合路径能跑通且不改变「无答案不召回」的基本行为；
 * - 这里不评估语义质量：本地哈希向量不是神经 embedding。
 */
class MemoryHybridRecallTest {

    private val scope = "hybrid-test"

    private fun seedEntities() = listOf(
        "/topics/office.md" to "项目排期用共享表格维护，会议纪要当天归档到对应项目目录。",
        "/topics/finance.md" to "家庭理财把应急金放在货币基金，定期定额投入宽基指数基金。",
        "/topics/pet.md" to "猫砂每天清理两次，底盆每周冲洗晾干后再铺新砂。",
        "/topics/travel.md" to "出差报销先贴发票，审批通过后三个工作日内到账。",
    ).map { (path, body) ->
        MemoryFileEntity(scope, path, "---\ntitle: $path\n---\n\n- [stated] $body", 1_700_000_000_000L)
    }

    private suspend fun seedRepository(): MemoryRepository {
        val dao = FakeMemoryDAO()
        seedEntities().forEach { dao.upsertFile(it) }
        return MemoryRepository(dao)
    }

    @Test
    fun `null provider recall is deterministic and keyword-only`() = runBlocking {
        val repository = seedRepository()
        repository.embeddingProvider = null

        val first = repository.searchRecallWithDiagnostics(scope, "会议纪要放在哪里归档")
        val second = repository.searchRecallWithDiagnostics(scope, "会议纪要放在哪里归档")
        assertEquals("同一查询两次召回必须一致", first.files.map { it.path }, second.files.map { it.path })

        val keyword = MemoryRecallEngine.rank(
            seedFiles(), MemoryRecallEngine.analyze("会议纪要放在哪里归档"), limit = 5,
        ).map { it.file.path }
        assertEquals("provider 为 null 时与纯关键词引擎路径一致", keyword, first.files.map { it.path })
    }

    @Test
    fun `local deterministic provider hybrid path returns results without crash`() = runBlocking {
        val repository = seedRepository()
        repository.embeddingProvider = LocalDeterministicEmbeddingProvider()

        val recall = repository.searchRecallWithDiagnostics(scope, "会议纪要当天归档到哪")
        assertTrue("混合路径至少要返回候选", recall.files.isNotEmpty())
        assertTrue(recall.files.all { !it.isDeleted && !it.isOutdated })
    }

    @Test
    fun `no-answer query stays empty with local provider`() = runBlocking {
        val repository = seedRepository()
        repository.embeddingProvider = LocalDeterministicEmbeddingProvider()

        val recall = repository.searchRecallWithDiagnostics(scope, "怎么给汽车换雪地胎")
        assertTrue("无答案查询不应被本地哈希向量顶出结果", recall.files.isEmpty())
    }

    @Test
    fun `vector cannot restore a note without the requested lens size`() = runBlocking {
        assertVectorRespectsRejection(
            query = "observatory telescope lens size",
            answer = "The observatory telescope lens size is 80 mm.",
            incomplete = "Store the observatory telescope lens in a case. " +
                "Inspect the observatory telescope lens before closing the case.",
            rejection = RecallOutcome.FILTERED_UNANSWERABLE_PROPERTY,
        )
    }

    @Test
    fun `vector cannot restore a transcript note without PDF support`() = runBlocking {
        assertVectorRespectsRejection(
            query = "conversation transcript export pdf",
            answer = "The conversation transcript export supports PDF.",
            incomplete = "The conversation transcript export supports markdown. " +
                "The conversation transcript export was tested again.",
            rejection = RecallOutcome.FILTERED_UNANSWERABLE_TARGET,
        )
    }

    private suspend fun assertVectorRespectsRejection(
        query: String,
        answer: String,
        incomplete: String,
        rejection: RecallOutcome,
    ) {
        val acceptedPath = "/topics/verified.md"
        val incompletePath = "/topics/inventory.md"
        val dao = FakeMemoryDAO()
        dao.upsertFiles(
            listOf(
                MemoryFileEntity(scope, acceptedPath, "---\ntitle: Verified specification\n---\n\n$answer", 1L),
                MemoryFileEntity(
                    scope, incompletePath, "---\ntitle: Workshop inventory\nimportance: 4\n---\n\n$incomplete", 1L,
                ),
            ),
        )
        val repository = MemoryRepository(dao)
        val provider = requireNotNull(repository.embeddingProvider)
        val candidate = repository.getFiles(scope).single { it.path == incompletePath }
        val cosine = requireNotNull(
            cosineSimilarity(requireNotNull(provider.embed(query)), requireNotNull(provider.embed(candidate.recallContent))),
        )
        assertTrue("Fixture must reach the real vector threshold", cosine >= provider.minCosine)

        val recall = repository.searchRecallWithDiagnostics(scope, query, 5)
        assertTrue(recall.decisions.any { it.path == incompletePath && it.outcome == rejection })
        assertEquals(listOf(acceptedPath), recall.files.map { it.path })
    }

    private suspend fun seedFiles(): List<me.rerere.rikkahub.data.model.MemoryFile> = seedRepository().getFiles(scope)
}
