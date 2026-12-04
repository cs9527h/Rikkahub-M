package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-038：本地确定性向量来源的性质。
 *
 * 这里不评估语义质量（本地哈希向量不是神经 embedding），只锁住离线兜底路径必须满足的
 * 工程性质：确定性、定长、空输入可识别、词面重叠的文本比不相关文本更近。
 */
class LocalDeterministicEmbeddingProviderTest {

    private val provider = LocalDeterministicEmbeddingProvider()

    @Test
    fun `same text produces identical vector`() = runBlocking {
        val first = requireNotNull(provider.embed("我每周三晚上去上陶艺课")) { "同一文本必须产出向量" }
        val second = requireNotNull(provider.embed("我每周三晚上去上陶艺课")) { "同一文本必须产出向量" }
        assertTrue("同一文本两次向量必须一致", first.contentEquals(second))
    }

    @Test
    fun `blank or empty text returns null`() = runBlocking {
        assertNull(provider.embed(""))
        assertNull(provider.embed("   \n\t "))
    }

    @Test
    fun `vector dimension matches provider dimension`() = runBlocking {
        val vector = provider.embed("gradle 打包 apk")
        assertNotNull(vector)
        assertEquals(LocalDeterministicEmbeddingProvider.DIM, provider.dimension)
        assertEquals(provider.dimension, vector!!.size)
    }

    @Test
    fun `shared tokens are closer than disjoint text`() = runBlocking {
        val query = provider.embed("周末去陶艺课上拉坯")
        val shared = provider.embed("陶艺课每周三晚上参加")
        val disjoint = provider.embed("月球背面的环形山形成于陨石撞击")
        assertNotNull(query); assertNotNull(shared); assertNotNull(disjoint)
        val sharedSimilarity = cosineSimilarity(query!!, shared!!)!!
        val disjointSimilarity = cosineSimilarity(query, disjoint!!)!!
        assertTrue(
            "词面重叠文本相似度 $sharedSimilarity 应高于不相关文本 $disjointSimilarity",
            sharedSimilarity > disjointSimilarity,
        )
    }

    @Test
    fun `normalization ignores case whitespace and punctuation`() = runBlocking {
        val a = requireNotNull(provider.embed("Gradle 打包 APK")) { "非空文本必须产出向量" }
        val b = requireNotNull(provider.embed("gradle，打包 apk！")) { "非空文本必须产出向量" }
        assertTrue("大小写/空白/标点归一后向量必须一致", a.contentEquals(b))
    }

}
