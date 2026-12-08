package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.model.MemoryFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-038 关键词 + 向量混合召回与离线回退的用例。
 *
 * 向量由调用方算好后放进 [MemoryVectorIndex]；没有向量（vectors/queryVector 为 null）时
 * 走纯关键词路径，行为与加向量之前完全一致。向量带版本号：正文改过旧向量自动失效；
 * 已删除、已过时、维度不符、低于阈值的向量一律不参与合并。
 */
class MemoryVectorFusionTest {

    private fun file(path: String, body: String) = MemoryFile(
        path = path,
        content = "---\ntitle: $path\n---\n\n- [stated] $body",
        updatedAt = 1_700_000_000_000L,
    )

    @Test
    fun `cosine similarity handles identical orthogonal mismatch zero and nan`() {
        assertEquals(1f, cosineSimilarity(floatArrayOf(1f, 0f), floatArrayOf(1f, 0f))!!, 1e-6f)
        assertEquals(0f, cosineSimilarity(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f))!!, 1e-6f)
        assertNull(cosineSimilarity(floatArrayOf(1f), floatArrayOf(1f, 2f)))
        assertNull(cosineSimilarity(floatArrayOf(0f, 0f), floatArrayOf(1f, 1f)))
        assertNull(cosineSimilarity(floatArrayOf(Float.NaN, 1f), floatArrayOf(1f, 1f)))
        assertNull(cosineSimilarity(floatArrayOf(), floatArrayOf(1f)))
    }

    @Test
    fun `vector boosts keyword hit and surfaces semantic-only candidate`() {
        val keyword = file("/topics/keyword.md", "关键词命中的记忆，聊露营炉具")
        val semantic = file("/topics/semantic.md", "换一种说法也能对上的相近主题记录")
        val files = listOf(keyword, semantic)
        val queryVector = floatArrayOf(1f, 0f)
        val index = MemoryVectorIndex(
            mapOf(
                keyword.path to MemoryVector(keyword.version, floatArrayOf(1f, 0f)),
                semantic.path to MemoryVector(semantic.version, floatArrayOf(0.95f, 0.1f)),
            ),
        )

        val ranked = MemoryRecallEngine.rank(
            files,
            MemoryRecallEngine.analyze("露营炉具"),
            limit = 5,
            vectors = index,
            queryVector = queryVector,
        )
        val byPath = ranked.associate { it.file.path to it }
        assertTrue("关键词命中的记忆应被向量相似度加分", byPath.getValue(keyword.path).reasons.any { it.startsWith("vector:") })
        assertTrue("关键词零命中但语义近的记忆应作为 stage 6 补进结果", byPath.containsKey(semantic.path))
        assertEquals(MemoryVectorIndex.VECTOR_STAGE, byPath.getValue(semantic.path).stage)
    }

    @Test
    fun `stale deleted and outdated vectors are excluded`() {
        val active = file("/topics/active.md", "有效记忆")
        val deleted = file("/topics/deleted.md", "已删除记忆").copy(deletedAt = 1_700_000_000_001L)
        val outdated = file("/topics/outdated.md", "过时记忆").let {
            it.copy(content = it.contentWithOutdated(true))
        }
        val staleVersion = file("/topics/stale.md", "版本过期的记忆")
        val index = MemoryVectorIndex(
            mapOf(
                active.path to MemoryVector(active.version, floatArrayOf(1f, 0f)),
                deleted.path to MemoryVector(deleted.version, floatArrayOf(1f, 0f)),
                outdated.path to MemoryVector(outdated.version, floatArrayOf(1f, 0f)),
                staleVersion.path to MemoryVector("obsolete-version", floatArrayOf(1f, 0f)),
            ),
        )
        val queryVector = floatArrayOf(1f, 0f)
        assertEquals(1f, index.similarityOf(active, queryVector)!!, 1e-6f)
        assertNull(index.similarityOf(deleted, queryVector))
        assertNull(index.similarityOf(outdated, queryVector))
        assertNull(index.similarityOf(staleVersion, queryVector))
    }

    @Test
    fun `vector-only candidate still drops when the asked property is missing`() {
        val hobby = file("/topics/dance.md", "每周去跳一次舞，出汗后再拉伸")
        val files = listOf(hobby)
        val queryVector = floatArrayOf(1f, 0f)
        val index = MemoryVectorIndex(
            mapOf(hobby.path to MemoryVector(hobby.version, floatArrayOf(0.95f, 0.1f))),
        )
        val ranked = MemoryRecallEngine.rank(
            files,
            MemoryRecallEngine.analyze("舞蹈老师是谁"),
            limit = 5,
            vectors = index,
            queryVector = queryVector,
        )
        assertTrue(
            "问人物而记忆里没写老师/教练/导演，向量补招也不得把它顶进来",
            ranked.none { it.file.path == hobby.path },
        )
    }

    @Test
    fun `null vectors keep keyword-only ranking unchanged`() {
        val files = listOf(
            file("/topics/a.md", "露营炉具气罐竖直放置"),
            file("/topics/b.md", "帐篷地钉固定四角"),
        )
        val query = MemoryRecallEngine.analyze("露营炉具怎么放")
        val withNull = MemoryRecallEngine.rank(files, query, limit = 5, vectors = null, queryVector = null)
        val keywordOnly = MemoryRecallEngine.rank(files, query, limit = 5)
        assertEquals(keywordOnly.map { it.file.path }, withNull.map { it.file.path })
    }
}
