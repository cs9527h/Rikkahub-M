package me.rerere.rikkahub.data.repository

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.ai.memory.EmbeddingProvider
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-038：生产召回路径上的向量接入与离线回退。
 *
 * - provider 置 null：走纯关键词路径，与接入向量前一致；
 * - provider 存在但 embed 返回 null：同样逐字节回退，不能崩、不能误召回；
 * - 默认本地确定性 provider：混合路径能正常出结果。
 */
class MemoryRepositoryEmbeddingFallbackTest {

    private val scope = "embedding-fallback"

    private suspend fun repositoryWithFiles(): MemoryRepository {
        val dao = FakeMemoryDAO()
        dao.upsertFiles(
            listOf(
                MemoryFileEntity(
                    scope, "/topics/ceramics.md",
                    "---\ntitle: 陶艺课\n---\n\n- [stated] 每周三晚上去上陶艺课，学习拉坯",
                    1_700_000_000_000L,
                ),
                MemoryFileEntity(
                    scope, "/topics/ferry.md",
                    "---\ntitle: 渡船\n---\n\n- [stated] 带自行车坐渡船要走货运坡道",
                    1_700_000_000_000L,
                ),
            ),
        )
        return MemoryRepository(dao)
    }

    @Test
    fun `null provider recalls by keyword only`() = runBlocking {
        val repository = repositoryWithFiles()
        repository.embeddingProvider = null

        val result = repository.searchRecallWithDiagnostics(scope, "陶艺课是什么时候上的", limit = 5)
        assertEquals(2, result.considered)
        assertTrue(result.files.any { it.path == "/topics/ceramics.md" })
    }

    @Test
    fun `provider returning null falls back without crashing`() = runBlocking {
        val repository = repositoryWithFiles()
        repository.embeddingProvider = object : EmbeddingProvider {
            override val dimension: Int = 128
            override suspend fun embed(text: String): FloatArray? = null
        }

        val result = repository.searchRecallWithDiagnostics(scope, "渡船自行车怎么上车", limit = 5)
        assertEquals(2, result.considered)
        assertTrue(result.files.any { it.path == "/topics/ferry.md" })
    }

    @Test
    fun `default local provider runs hybrid recall`() = runBlocking {
        val repository = repositoryWithFiles()

        val result = repository.searchRecallWithDiagnostics(scope, "陶艺拉坯安排在周几", limit = 5)
        assertEquals(2, result.considered)
        assertTrue("混合路径至少应返回一条候选", result.files.isNotEmpty())
    }
}
