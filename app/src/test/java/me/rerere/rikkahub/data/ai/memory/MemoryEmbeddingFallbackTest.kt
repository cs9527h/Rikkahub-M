package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-038：向量服务不可用时必须回退，绝不能把异常抛到聊天路径上。
 */
class MemoryEmbeddingFallbackTest {

    private class ThrowingProvider : EmbeddingProvider {
        override val dimension: Int = 8
        override fun embed(text: String): FloatArray = error("embedding service down")
    }

    private class HangingProvider : EmbeddingProvider {
        override val dimension: Int = 8
        override fun embed(text: String): FloatArray {
            Thread.sleep(5_000)
            return FloatArray(8) { 1f }
        }
    }

    private companion object {
        const val SCOPE = "embedding-fallback"

        fun memory(path: String, body: String) = MemoryFileEntity(
            SCOPE,
            path,
            "---\ntitle: ${path.substringAfterLast('/').removeSuffix(".md")}\n---\n\n- [stated] $body",
            1_700_000_000_000L,
        )
    }

    @Test
    fun `throwing provider still returns keyword results`() = runBlocking {
        val dao = FakeMemoryDAO().also {
            it.upsertFiles(
                listOf(
                    memory("/topics/camp.md", "露营炉具气罐要竖直放置"),
                    memory("/topics/tent.md", "帐篷地钉固定四角"),
                ),
            )
        }
        val repository = MemoryRepository(dao, ThrowingProvider())
        val result = repository.searchRecallWithDiagnostics(SCOPE, "露营炉具怎么放", limit = 5)
        assertTrue("关键词结果不能因为向量异常而丢失", result.files.isNotEmpty())
        assertTrue("回退要可诊断", result.vectorFallback)
        assertFalse(result.vectorFallbackReason.isNullOrBlank())
    }

    @Test
    fun `hanging provider times out without blocking the recall`() = runBlocking {
        val dao = FakeMemoryDAO().also {
            it.upsertFiles(listOf(memory("/topics/tent.md", "帐篷地钉固定四角")))
        }
        val repository = MemoryRepository(dao, HangingProvider())
        val started = System.currentTimeMillis()
        val result = repository.searchRecallWithDiagnostics(SCOPE, "帐篷怎么固定", limit = 5)
        val elapsed = System.currentTimeMillis() - started
        assertTrue("关键词召回必须返回", result.files.isNotEmpty())
        assertTrue("向量服务挂起不能拖住聊天，实测 ${elapsed}ms", elapsed < 1_000)
        assertTrue(result.vectorFallback)
    }
}
