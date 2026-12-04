package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.ai.memory.MemoryDropReason.DUPLICATE
import me.rerere.rikkahub.data.ai.memory.MemoryDropReason.META_COMMENTARY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-032/034/035：自动提取的价值判定、近似重复与中文数字/否定冲突。
 *
 * 只使用纯函数，不联网、不碰数据库。
 */
class MemoryExtractionHardeningTest {

    @Test
    fun `conversation narration is not a durable fact`() {
        val facts = listOf(
            "用户问我明天天气怎么样",
            "本轮对话里用户表示想换工作",
            "助理解释了数据库迁移的步骤",
        )
        for (fact in facts) {
            val verdict = MemoryValueGate.judge(MemoryFactInput(fact = fact, evidence = fact.take(8)))
            assertEquals("应当丢弃：$fact（实际 ${verdict.reason}）", META_COMMENTARY, verdict.reason)
        }
        assertTrue(
            "「我问过房东，他说下周修」包含可复用的维修安排，不能按元叙述误杀",
            MemoryValueGate.judge(MemoryFactInput("我问过房东，他说下周三来修水管", "房东说下周三来修")).keep,
        )
    }

    @Test
    fun `paraphrased duplicates are dropped inside one batch`() {
        val result = MemoryValueGate.judgeAll(
            listOf(
                MemoryFactInput("我对花生严重过敏，点菜前必须确认有没有花生成分", "花生过敏，点菜前确认"),
                MemoryFactInput("我对花生严重过敏，点菜之前必须确认菜品有没有花生成分", "花生过敏，点菜前确认"),
                MemoryFactInput("房租预算每月不超过三千五百元", "房租预算三千五"),
            ),
        )
        println("RM-032 kept=${result.kept.map { it.text }} dropped=${result.dropped.map { it.text to it.reason }}")
        assertEquals(2, result.kept.size)
        assertTrue(result.dropped.any { it.reason == DUPLICATE })
        assertTrue("数字不同的两条不能当重复", result.kept.any { "三千五" in it.text })
    }

    @Test
    fun `chinese numerals are extracted for conflict detection`() {
        assertEquals(3500, MemoryConflictDetector.chineseNumberToInt("三千五百"))
        assertEquals(3500, MemoryConflictDetector.chineseNumberToInt("三千五"))
        assertEquals(12, MemoryConflictDetector.chineseNumberToInt("十二"))
        assertEquals(42, MemoryConflictDetector.chineseNumberToInt("四十二"))
        assertTrue(MemoryConflictDetector.numbers("预算三千五，三月十二号").containsAll(listOf("3500", "3", "12")))
    }

    @Test
    fun `chinese numeral changes are detected as conflicts`() {
        val old = "- [stated] 每周房租预算三千五"
        val new = "- [stated] 每周房租预算四千二"
        val conflicts = MemoryConflictDetector.findConflicts(new, old)
        assertTrue("数字变化应报冲突：$conflicts", conflicts.any { it.reason.contains("数字") })
    }

    @Test
    fun `buzhio is not treated as negation`() {
        assertFalse(MemoryConflictDetector.hasNegation("这家店的面不错"))
        assertTrue(MemoryConflictDetector.hasNegation("我不吃香菜"))
        assertFalse(
            "「不错」和「好」不应因为一个不字被判成相反表述",
            MemoryConflictDetector.findConflicts("- [stated] 这家店的面不错", "- [stated] 这家店的面很好").isNotEmpty(),
        )
    }
}
