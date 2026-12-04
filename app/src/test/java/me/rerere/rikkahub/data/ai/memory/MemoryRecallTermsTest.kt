package me.rerere.rikkahub.data.ai.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁住 recallTerms 的分词契约。
 *
 * 背景：API 26 的 java.util.regex 不支持 `\p{IsHan}`，MemoryRecall 的 words 曾经在类初始化时
 * 抛 PatternSyntaxException，模拟器上第一次召回就崩。汉字分支改用显式 BMP 区间后，这里用
 * 纯 JVM 用例固定住「汉字连续段切二元组、含 ASCII 的混合段按整词、停用词丢弃」的语义，
 * 避免以后换回某个只在桌面 JVM 上成立的写法而悄悄改变分词结果。
 */
class MemoryRecallTermsTest {

    @Test
    fun `chinese run is split into overlapping bigrams`() {
        assertEquals(
            setOf("阅读", "读软", "软件", "件要", "要求"),
            recallTerms("阅读软件要求"),
        )
    }

    @Test
    fun `single chinese character produces no term`() {
        assertTrue(recallTerms("我").isEmpty())
    }

    @Test
    fun `stop words are dropped`() {
        assertTrue(recallTerms("什么").isEmpty())
    }

    @Test
    fun `mixed ascii and chinese segment stays whole when it does not start with chinese`() {
        // 命中「记忆」后，第二分支把 rm-065项目隔离 当作一个整体词；这是修复前的既有语义。
        assertEquals(
            setOf("记忆", "rm-065项目隔离"),
            recallTerms("记忆rm-065项目隔离"),
        )
    }

    @Test
    fun `latin words keep their punctuation split`() {
        assertEquals(
            setOf("rm-065", "项目", "目隔", "隔离"),
            recallTerms("RM-065 项目隔离"),
        )
    }

    @Test
    fun `term count is bounded even for long queries`() {
        val long = buildString { repeat(400) { append("项目记忆") } }
        assertTrue(recallTerms(long).size <= 48)
    }
}
