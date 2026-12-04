package me.rerere.rikkahub.data.ai.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-032：判定要真的接在历史提取的产出上。
 *
 * `HistoryMemoryWorker` → `HistoryMemoryManager.run` → [parseHistoryCandidates] 这条链路上，
 * 模型返回的每一条都在这里过 [MemoryValueGate]；本用例锁住「噪声不落库、来源字段保留」。
 */
class HistoryMemoryExtractionNoiseTest {

    private val excerpts = listOf(
        HistoryExcerpt(
            messageId = "synthetic-message",
            time = "2020-01-01T00:00",
            text = "我住在杭州西湖区文一西路。我不吃香菜，点外卖要注意。帮我查一下明天的天气。谢谢。",
        ),
    )

    @Test
    fun noiseIsDroppedBeforeItBecomesACandidate() {
        val payload = """
            [
              {"segment":0,"category":"profile","subject":"居住地","fact":"我住在杭州西湖区文一西路。","evidence":"我住在杭州西湖区文一西路"},
              {"segment":0,"category":"preferences","subject":"饮食","fact":"我不吃香菜，点外卖要注意。","evidence":"我不吃香菜，点外卖要注意"},
              {"segment":0,"category":"ongoing","subject":"天气","fact":"帮我查一下明天的天气。","evidence":"帮我查一下明天的天气"},
              {"segment":0,"category":"profile","subject":"客套","fact":"谢谢。","evidence":"谢谢"}
            ]
        """.trimIndent()
        val facts = parseHistoryCandidates(payload, excerpts, "synthetic-job", "synthetic-conversation").candidates

        assertEquals(2, facts.size)
        assertEquals(listOf("我住在杭州西湖区文一西路", "我不吃香菜，点外卖要注意"), facts.map { it.fact })
        // 来源信息必须跟着事实一起留下，否则以后没法回答「这条是哪次聊天说的」
        facts.forEach { fact ->
            assertEquals("synthetic-message", fact.messageId)
            assertEquals("synthetic-conversation", fact.conversationId)
            assertEquals("2020-01-01T00:00", fact.sourceTime)
            assertEquals("synthetic-job", fact.jobId)
            assertTrue(fact.evidence.isNotBlank())
        }
    }

    @Test
    fun oneExcerptWithOnlyNoiseProducesNoCandidates() {
        val payload = """
            [
              {"segment":0,"category":"preferences","subject":"问句","fact":"明天的天气怎么样？","evidence":"明天的天气"},
              {"segment":0,"category":"ongoing","subject":"任务","fact":"给我总结一下上面那段代码做了什么","evidence":"给我总结一下"}
            ]
        """.trimIndent()
        val facts = parseHistoryCandidates(payload, excerpts, "synthetic-job", "synthetic-conversation").candidates
        assertTrue("只有问句和临时任务时不该留下候选", facts.isEmpty())
    }

    @Test
    fun evidenceOutsideTheExcerptIsStillRejected() {
        val payload = """
            [
              {"segment":0,"category":"profile","subject":"居住地","fact":"我住在广州天河区体育西路。","evidence":"我住在广州天河区体育西路"}
            ]
        """.trimIndent()
        assertNull(parseHistoryCandidates(payload, excerpts, "job", "conversation").candidates.firstOrNull())
    }

    @Test
    fun alteredTimeOrPolarityIsRejectedEvenWhenTheQuoteIsGenuine() {
        val quote = "夜班巡查在九点开始，不开屋顶检修门"
        val payload = """
            [
              {"segment":0,"category":"requirements","subject":"巡查","fact":"夜班巡查在十点开始，不开屋顶检修门","evidence":"$quote"},
              {"segment":0,"category":"requirements","subject":"巡查","fact":"夜班巡查在九点开始，开屋顶检修门","evidence":"$quote"},
              {"segment":0,"category":"requirements","subject":"巡查","fact":"$quote","evidence":"$quote"}
            ]
        """.trimIndent()
        val parsed = parseHistoryCandidates(payload, listOf(HistoryExcerpt("source", "2025-01-01", quote)), "job", "chat")
        assertEquals(listOf(quote), parsed.candidates.map { it.fact })
        assertEquals(listOf(MemoryDropReason.CONTRADICTS_EVIDENCE, MemoryDropReason.CONTRADICTS_EVIDENCE), parsed.dropped.map { it.reason })
    }
}
