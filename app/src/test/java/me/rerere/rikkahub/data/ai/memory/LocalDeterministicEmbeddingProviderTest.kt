package me.rerere.rikkahub.data.ai.memory

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
    fun `same text produces identical vector`() {
        val first = provider.embed("我每周三晚上去上陶艺课")
        val second = provider.embed("我每周三晚上去上陶艺课")
        assertNotNull(first)
        assertNotNull(second)
        assertArrayEquals(first!!, second!!)
    }

    @Test
    fun `blank or empty text returns null`() {
        assertNull(provider.embed(""))
        assertNull(provider.embed("   \n\t "))
    }

    @Test
    fun `vector dimension matches provider dimension`() {
        val vector = provider.embed("gradle 打包 apk")
        assertNotNull(vector)
        assertEquals(LocalDeterministicEmbeddingProvider.DIM, provider.dimension)
        assertEquals(provider.dimension, vector!!.size)
    }

    @Test
    fun `shared tokens are closer than disjoint text`() {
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
    fun `normalization ignores case whitespace and punctuation`() {
        val a = provider.embed("Gradle 打包 APK")
        val b = provider.embed("gradle，打包 apk！")
        assertNotNull(a)
        assertNotNull(b)
        assertArrayEquals(a!!, b!!)
    }

    private fun assertNotNull(value: Any?) {
        assertTrue(value != null)
    }
}
