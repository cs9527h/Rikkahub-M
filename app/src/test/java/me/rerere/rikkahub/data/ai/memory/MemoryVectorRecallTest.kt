package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.model.MemoryFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-038：关键词 + 向量混合召回，以及没有向量时的离线回退。
 *
 * 这里的向量都是手工构造的确定性数组，不依赖任何 embedding 服务；
 * 目的是锁住「融合规则」和「阈值语义」，而不是给召回质量打分（那是 `MemoryRecallEvalTest` 的事）。
 */
class MemoryVectorRecallTest {

    private fun memory(path: String, title: String, body: String, updatedAt: Long = 1_700_000_000_000) =
        MemoryFile(
            path = path,
            content = "---\ntitle: $title\n---\n$body",
            updatedAt = updatedAt,
        )

    private fun indexOf(vararg pairs: Pair<MemoryFile, FloatArray>) =
        MemoryVectorIndex(pairs.associate { (file, values) -> file.path to MemoryVector(file.version, values) })

    // --- 余弦本身 ---

    @Test
    fun cosineHandlesIdenticalOrthogonalAndDegenerateInputs() {
        assertEquals(1f, cosineSimilarity(floatArrayOf(1f, 2f, 3f), floatArrayOf(1f, 2f, 3f)))
        assertEquals(0f, cosineSimilarity(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)))
        // 维度不同、全零、含 NaN 都不是「不相似」，而是算不了，必须返回 null 让它被忽略
        assertNull(cosineSimilarity(floatArrayOf(1f, 0f), floatArrayOf(1f, 0f, 0f)))
        assertNull(cosineSimilarity(floatArrayOf(0f, 0f), floatArrayOf(1f, 1f)))
        assertNull(cosineSimilarity(floatArrayOf(Float.NaN, 1f), floatArrayOf(1f, 1f)))
    }

    // --- 索引的失效规则 ---

    @Test
    fun staleVectorIsIgnoredAfterContentChanges() {
        val file = memory("a.md", "部署", "gradle 打包 apk")
        val index = indexOf(file to floatArrayOf(1f, 0f))
        assertEquals(1f, index.similarityOf(file, floatArrayOf(1f, 0f)))

        val edited = file.copy(content = file.content + "\n再补一句说明")
        assertNull("正文变了，旧向量必须失效", index.similarityOf(edited, floatArrayOf(1f, 0f)))
    }

    @Test
    fun outdatedAndDeletedMemoriesAreNeverReturnedByVectors() {
        val outdated = memory("o.md", "过时", "gradle 打包").copy(
            content = "---\ntitle: 过时\noutdated: true\n---\ngradle 打包",
        )
        val deleted = memory("d.md", "删除", "gradle 打包").copy(deletedAt = 1_700_000_100_000)
        val index = indexOf(
            outdated to floatArrayOf(1f, 0f),
            deleted to floatArrayOf(1f, 0f),
        )
        assertNull(index.similarityOf(outdated, floatArrayOf(1f, 0f)))
        assertNull(index.similarityOf(deleted, floatArrayOf(1f, 0f)))
        assertTrue(index.similarities(listOf(outdated, deleted), floatArrayOf(1f, 0f)).isEmpty())
    }

    @Test
    fun similarityBelowThresholdIsDropped() {
        val file = memory("a.md", "部署", "gradle 打包 apk")
        // 与查询近乎正交：低于 MIN_COSINE，不能把无关记忆塞进上下文
        val index = indexOf(file to floatArrayOf(0.2f, 1f))
        val similarity = cosineSimilarity(floatArrayOf(0.2f, 1f), floatArrayOf(1f, 0f))!!
        assertTrue("前提：这条向量确实低于阈值", similarity < MemoryVectorIndex.MIN_COSINE)
        assertNull(index.similarityOf(file, floatArrayOf(1f, 0f)))
    }

    // --- 融合 ---

    @Test
    fun keywordOnlyRankingIsUnchangedWhenNoVectorsAreGiven() {
        val files = listOf(
            memory("a.md", "部署", "gradle 打包 apk 并签名"),
            memory("b.md", "发布", "上传安装包到商店时填写版本说明"),
        )
        val query = MemoryRecallEngine.analyze("gradle 打包 apk")
        val withoutArgs = MemoryRecallEngine.rank(files, query)
        val explicitNull = MemoryRecallEngine.rank(files, query, vectors = null, queryVector = null)
        assertEquals(withoutArgs.map { it.file.path }, explicitNull.map { it.file.path })
        assertEquals(withoutArgs.map { it.score }, explicitNull.map { it.score })
        assertTrue("关键词命中的文件要在结果里", withoutArgs.any { it.file.path == "a.md" })
    }

    @Test
    fun vectorSurfacesSemanticMatchThatKeywordsCannotReach() {
        val keywordHit = memory("a.md", "部署", "gradle 打包 apk 并签名")
        val semanticOnly = memory("b.md", "会议安排", "周三下午三点在三楼会议室开评审会")
        val files = listOf(keywordHit, semanticOnly)
        val query = MemoryRecallEngine.analyze("gradle 打包 apk")

        val keywordOnly = MemoryRecallEngine.rank(files, query)
        assertFalse(
            "前提：关键词路径召不回这条",
            keywordOnly.any { it.file.path == "b.md" },
        )

        val vectors = indexOf(
            keywordHit to floatArrayOf(0.9f, 0.1f),
            semanticOnly to floatArrayOf(0.99f, 0.05f),
        )
        val fused = MemoryRecallEngine.rank(files, query, vectors = vectors, queryVector = floatArrayOf(1f, 0f))
        val surfaced = fused.firstOrNull { it.file.path == "b.md" }
        assertNotNull("语义相近但没有关键词重叠的记忆应被向量补进结果", surfaced)
        assertEquals(MemoryVectorIndex.VECTOR_STAGE, surfaced!!.stage)
        assertTrue(surfaced.reasons.any { it.startsWith("vector:") })
    }

    @Test
    fun vectorBoostAddsToKeywordScoreWithoutReplacingIt() {
        val file = memory("a.md", "部署", "gradle 打包 apk 并签名")
        val query = MemoryRecallEngine.analyze("gradle 打包 apk")
        val base = MemoryRecallEngine.rank(listOf(file), query).first { it.file.path == "a.md" }

        val vectors = indexOf(file to floatArrayOf(1f, 0f))
        val boosted = MemoryRecallEngine.rank(
            listOf(file),
            query,
            vectors = vectors,
            queryVector = floatArrayOf(1f, 0f),
        ).first { it.file.path == "a.md" }

        val similarity = vectors.similarityOf(file, floatArrayOf(1f, 0f))!!
        assertEquals(
            base.score + (similarity * MemoryVectorIndex.KEYWORD_VECTOR_BOOST).toInt(),
            boosted.score,
        )
        // 关键词本身的理由必须保留，向量只是追加一条
        assertTrue(boosted.reasons.containsAll(base.reasons))
        assertTrue(boosted.reasons.size == base.reasons.size + 1)
    }

    @Test
    fun keywordHitStaysAheadOfSemanticOnlyCandidate() {
        val keywordHit = memory("a.md", "部署", "gradle 打包 apk 并签名")
        val semanticOnly = memory("b.md", "会议安排", "周三下午三点在三楼会议室开评审会")
        val files = listOf(keywordHit, semanticOnly)
        val vectors = indexOf(
            keywordHit to floatArrayOf(1f, 0f),
            semanticOnly to floatArrayOf(1f, 0f),
        )
        val ranked = MemoryRecallEngine.rank(
            files,
            MemoryRecallEngine.analyze("gradle 打包 apk"),
            vectors = vectors,
            queryVector = floatArrayOf(1f, 0f),
        )
        assertEquals("明确命中的记忆不能被纯语义召回顶下去", "a.md", ranked.first().file.path)
    }

    @Test
    fun fusedResultStillRespectsLimit() {
        val files = (1..5).map { memory("m$it.md", "笔记$it", "gradle 打包 apk 第 $it 份") }
        val vectors = indexOf(*files.map { it to floatArrayOf(1f, 0f) }.toTypedArray())
        val ranked = MemoryRecallEngine.rank(
            files,
            MemoryRecallEngine.analyze("gradle 打包 apk"),
            limit = 3,
            vectors = vectors,
            queryVector = floatArrayOf(1f, 0f),
        )
        assertEquals(3, ranked.size)
    }
}
