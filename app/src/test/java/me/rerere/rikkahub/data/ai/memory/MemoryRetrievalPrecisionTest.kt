package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-033 精度与召回改造的回归用例。
 *
 * 语料是本文自造的小型「暖通/出行/家庭」场景，**不是**任何评测集的题目；
 * 断言的是通用规则：套话不证明答案、属性缺失要弃权、同义/跨语言概念能召回。
 */
class MemoryRetrievalPrecisionTest {

    private companion object {
        const val SCOPE = "precision"

        fun file(path: String, title: String, body: String, aliases: List<String> = emptyList()) =
            MemoryFileEntity(
                SCOPE,
                path,
                buildString {
                    appendLine("---")
                    appendLine("title: $title")
                    if (aliases.isNotEmpty()) appendLine("aliases: [${aliases.joinToString(", ")}]")
                    appendLine("---")
                    appendLine()
                    appendLine("- [stated] $body")
                },
                1_700_000_000_000L,
            )
    }

    private suspend fun repository(vararg files: MemoryFileEntity): MemoryRepository =
        MemoryRepository(FakeMemoryDAO().also { it.upsertFiles(files.toList()) })

    @Test
    fun `generic measure words alone cannot surface a memory`() = runBlocking {
        val repo = repository(
            file("/topics/commute.md", "通勤路线", "上下班坐地铁二号线，路上单程四十分钟"),
            file("/topics/plants.md", "阳台绿植", "阳台养了绿萝，多肉两周浇一次水"),
            file("/topics/heater.md", "热水器温度", "燃气热水器冬天调到四十二度，洗澡不会忽冷忽热"),
        )

        for (query in listOf(
            "烤箱预热一般需要多少分钟",
            "图书馆一次最多可以借几本书",
            "火星表面平均温度是多少",
            "明天本地会不会下雪",
        )) {
            val result = repo.searchRecallWithDiagnostics(SCOPE, query, limit = 5)
            assertTrue("$query 只命中套话，不能召回：${result.files.map { it.path }}", result.files.isEmpty())
        }
    }

    @Test
    fun `topic anchor plus answer evidence still recalls`() = runBlocking {
        val repo = repository(
            file("/topics/heater.md", "热水器温度", "燃气热水器冬天调到四十二度，洗澡不会忽冷忽热"),
            file("/topics/commute.md", "通勤路线", "上下班坐地铁二号线，路上单程四十分钟"),
        )
        val result = repo.searchRecallWithDiagnostics(SCOPE, "燃气热水器冬天调到多少度", limit = 5)
        assertEquals(listOf("/topics/heater.md"), result.files.map { it.path })
        assertFalse(result.vectorUsed)
    }

    @Test
    fun `missing brand is abstained even when the entity matches`() = runBlocking {
        val repo = repository(
            file("/topics/hotpot.md", "火锅忌口", "不吃香菜，点火锅、外卖都会备注不要放香菜，也不吃辣"),
            file("/topics/travel.md", "京都旅行", "上次去京都住在祇园附近，春天樱花季游客很多"),
        )
        val result = repo.searchRecallWithDiagnostics(SCOPE, "附近哪家火锅底料最辣最好吃", limit = 5)
        assertTrue("问了品牌/店家但记忆没提，应弃权：${result.files.map { it.path }}", result.files.isEmpty())
    }

    @Test
    fun `synonym and cross language concepts recall the right note`() = runBlocking {
        val repo = repository(
            file("/topics/instrument.md", "吉他练习", "自学木吉他，目前在练一首指弹曲"),
            file("/topics/language.md", "日语学习", "在自学日语，目前背到 N2 词汇，每天听一课听力"),
            file("/topics/ticket.md", "票价记录", "周末去美术馆的票价是 60 元，学生票半价"),
        )

        val instrument = repo.searchRecallWithDiagnostics(SCOPE, "乐器学到什么阶段了", limit = 5)
        assertEquals(listOf("/topics/instrument.md"), instrument.files.map { it.path })

        val language = repo.searchRecallWithDiagnostics(SCOPE, "最近在学哪门外语", limit = 5)
        assertEquals(listOf("/topics/language.md"), language.files.map { it.path })

        val price = repo.searchRecallWithDiagnostics(SCOPE, "How much is the museum ticket?", limit = 5)
        assertEquals(listOf("/topics/ticket.md"), price.files.map { it.path })
    }

    @Test
    fun `rate question does not accept a date as evidence`() = runBlocking {
        val repo = repository(
            file("/topics/salary.md", "工资卡", "工资卡是招商银行，房贷还款日在每月十号"),
        )
        val result = repo.searchRecallWithDiagnostics(SCOPE, "现在的房贷基准利率是几点几", limit = 5)
        val analyzed = MemoryRecallEngine.analyze("现在的房贷基准利率是几点几")
        println("RM-RATE types=${analyzed.answerTypes} props=${analyzed.properties} files=${result.files.map { it.path }} decisions=${result.decisions.map { it.path to it.outcome }}")
        assertTrue("问利率却只有还款日，应弃权：${result.files.map { it.path }}", result.files.isEmpty())
    }

    @Test
    fun `abstention is explainable in decisions`() = runBlocking {
        val repo = repository(
            file("/topics/hotpot.md", "火锅忌口", "不吃香菜，点火锅、外卖都会备注不要放香菜"),
        )
        val result = repo.searchRecallWithDiagnostics(SCOPE, "哪家火锅底料最辣", limit = 5)
        assertTrue(result.files.isEmpty())
        // 问了品牌/店家而记忆没提，诊断里给的是「缺属性」这条具体原因（#610 的取值口径），
        // 不是笼统的低相关；理由要能直接给人看。
        val abstained = result.decisions.firstOrNull {
            it.outcome == RecallOutcome.FILTERED_UNANSWERABLE_PROPERTY ||
                it.outcome == RecallOutcome.FILTERED_ABSTAINED
        }
        assertNotNull("弃权要能在诊断里看到原因：${result.decisions.map { it.path to it.outcome }}", abstained)
        assertTrue("弃权理由要说明缺了什么属性：${abstained!!.reason}", abstained.reason.isNotBlank())
    }
}
