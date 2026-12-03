package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.ai.memory.MemoryDropReason.DUPLICATE
import me.rerere.rikkahub.data.ai.memory.MemoryDropReason.FICTIONAL
import me.rerere.rikkahub.data.ai.memory.MemoryDropReason.FILLER_ONLY
import me.rerere.rikkahub.data.ai.memory.MemoryDropReason.QUESTION_ONLY
import me.rerere.rikkahub.data.ai.memory.MemoryDropReason.SECRET
import me.rerere.rikkahub.data.ai.memory.MemoryDropReason.TOO_SHORT
import me.rerere.rikkahub.data.ai.memory.MemoryDropReason.TRANSIENT_TASK
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-032 的提取判定：什么算「有价值的信息」，什么算噪声。
 *
 * 这里全部是纯函数，不联网、不碰数据库；生产路径上的一段（`parseHistoryCandidates`、
 * 后台整理的 `memory_write`/`memory_append`）用的是同一套判定，见
 * [HistoryMemoryExtractionNoiseTest] 与 [me.rerere.rikkahub.data.ai.tools.MemoryValueGateToolTest]。
 */
class MemoryValueGateTest {

    private fun judge(fact: String, evidence: String = "", stored: Set<String> = emptySet()) =
        MemoryValueGate.judge(MemoryFactInput(fact = fact, evidence = evidence), stored)

    @Test
    fun durableUserFactsAreKept() {
        val facts = listOf(
            "我不吃香菜，点外卖时要注意",
            "项目中用 Kotlin 写客户端，界面是 Jetpack Compose",
            "我对花生严重过敏，餐厅点菜前要先确认",
            "Likes noodles and cooks on Sundays",
        )
        for (fact in facts) {
            val verdict = judge(fact, fact.take(6))
            assertTrue("应当保留：$fact（实际 ${verdict.reason}）", verdict.keep)
            assertTrue(verdict.text.isNotBlank())
        }
    }

    @Test
    fun questionsAreNotFacts() {
        assertEquals(QUESTION_ONLY, judge("数据库版本现在是多少", "数据库版本").reason)
        assertEquals(QUESTION_ONLY, judge("How do I export the backup?", "backup").reason)
        assertEquals(QUESTION_ONLY, judge("这个配置要不要改一下吗", "配置").reason)
        assertEquals(QUESTION_ONLY, judge("发版前需要检查哪些东西", "发版前检查").reason)
    }

    @Test
    fun smallTalkIsDropped() {
        assertEquals(FILLER_ONLY, judge("谢谢，辛苦你了").reason)
        assertEquals(FILLER_ONLY, judge("OK, thanks!").reason)
        assertEquals(FILLER_ONLY, judge("收到，明白了").reason)
    }

    @Test
    fun transientTaskRequestsAreDropped() {
        assertEquals(TRANSIENT_TASK, judge("帮我查一下明天北京到上海的航班时刻").reason)
        assertEquals(TRANSIENT_TASK, judge("给我总结一下这段会议录音的要点").reason)
        assertEquals(TRANSIENT_TASK, judge("麻烦帮我看看这个报错").reason)
    }

    @Test
    fun fictionAndQuotedTextAreDropped() {
        assertEquals(FICTIONAL, judge("假如我是一个会魔法的图书管理员，住在塔里").reason)
        assertEquals(FICTIONAL, judge("写一段角色扮演的开场白给用户看").reason)
        assertEquals(FICTIONAL, judge("“这是引用别人的一段话，不是我说的”").reason)
    }

    @Test
    fun credentialsAreNeverStored() {
        // 和记忆写入工具共用同一层守卫：通过 Luhn 校验的卡号一律不写
        assertEquals(SECRET, judge("我的卡号是 4111111111111111，记一下").reason)
        // 纯数字但过不了 Luhn 的串不是卡号，不能凭「像数字」就当成凭据
        assertEquals(null, judge("我的订单号是 6222021234567890123，记一下").reason)
    }

    @Test
    fun tooShortFactsAreDropped() {
        assertEquals(FILLER_ONLY, judge("好").reason)
        assertEquals(TOO_SHORT, judge("嗯嗯嗯").reason)
    }

    @Test
    fun storedFactIsDuplicateEvenWithDifferentPunctuationAndWidth()
    {
        val original = "我不吃香菜，点外卖时要注意"
        val stored = setOf(factKey(original))
        assertEquals(DUPLICATE, judge("我不吃香菜,点外卖时要注意。", stored = stored).reason)
        // 全角/半角归一化后仍然是同一条
        assertEquals(DUPLICATE, judge("我不吃香菜，点外卖时要注意！", stored = stored).reason)
        assertNotEquals(DUPLICATE, judge("我喜欢吃香菜", stored = stored).reason)
    }

    @Test
    fun batchDeduplicatesAndKeepsOrder() {
        val inputs = listOf(
            MemoryFactInput("我住在杭州西湖区"),
            MemoryFactInput("我住在杭州西湖区。"),
            MemoryFactInput("谢谢"),
            MemoryFactInput("我养了一只叫团子的猫"),
        )
        val result = MemoryValueGate.judgeAll(inputs)
        assertEquals(2, result.kept.size)
        assertEquals("我住在杭州西湖区", result.kept.first().text)
        assertEquals(1, result.droppedByReason[DUPLICATE])
        assertEquals(1, result.droppedByReason[FILLER_ONLY])
    }

    @Test
    fun memoryLineIsJudgedWithoutItsPrefixAndSourceComment() {
        assertTrue(MemoryValueGate.judgeMemoryLine("- [stated] 每周三晚上去上陶艺课").keep)
        assertEquals(
            TRANSIENT_TASK,
            MemoryValueGate.judgeMemoryLine("- [stated] 帮我查一下陶艺课还开不开 <!-- history-source c m t j -->").reason,
        )
        assertEquals(DUPLICATE, MemoryValueGate.judgeMemoryLine("每周三晚上去上陶艺课", setOf(factKey("每周三晚上去上陶艺课"))).reason)
    }

    @Test
    fun fileBodyKeepsFactsAndReportsNoise() {
        val body = buildString {
            appendLine("---")
            appendLine("title: 每周安排")
            appendLine("---")
            appendLine("- [stated] 每周三晚上去上陶艺课")
            appendLine("- [stated] 帮我查一下陶艺课还开不开")
            appendLine("<!-- history-source c m t j -->")
        }
        val judged = MemoryValueGate.judgeBody(body)
        assertEquals(1, judged.kept.size)
        assertEquals(1, judged.dropped.size)
        assertEquals(TRANSIENT_TASK, judged.dropped.single().reason)
        // frontmatter 与来源注释不算事实，不能因为它们被「丢弃」就判成整份都是噪声
        assertFalse(judged.dropped.any { it.text.startsWith("title:") })
    }

    @Test
    fun sameInputAlwaysGivesSameVerdict() {
        val fact = "我对花生严重过敏，餐厅点菜前要先确认"
        val first = judge(fact, "我对花生严重过敏")
        val second = judge(fact, "我对花生严重过敏")
        assertEquals(first, second)
        assertEquals(first.key, second.key)
    }

    @Test
    fun statedFactKeysCollectsNormalizedKeys() {
        val keys = statedFactKeys(
            """
            ---
            title: 饮食
            ---
            - [stated] 我不吃香菜，点外卖时要注意
            - [stated] 我喜欢喝乌龙茶
            """.trimIndent(),
        )
        assertEquals(2, keys.size)
        assertTrue(factKey("我不吃香菜，点外卖时要注意") in keys)
        assertTrue(factKey("我喜欢喝乌龙茶") in keys)
    }
}
