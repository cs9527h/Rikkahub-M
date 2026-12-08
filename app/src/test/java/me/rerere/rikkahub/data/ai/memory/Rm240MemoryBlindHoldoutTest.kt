package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import kotlin.math.roundToInt

/**
 * 2.4.0「长期记忆系统」第五份冻结盲测集。
 *
 * 与既有四份语料（`Rm033IndependentCorpus`、`MemoryRecallEvalTest`、`rm033-blind-holdout`、
 * `rm033-abstention-holdout`、第四份 holdout）隔离：主题集中在育儿 / 饮食 / 居家收纳 /
 * 爱好 / 数码订阅 / 工作流程 / 人物 / 健康习惯 / 出行选座，事实与查询均为新写，不从既有用例派生，
 * 也不针对具体题目写死分支。
 *
 * 冻结口径：语料是资源文件，`FROZEN_SHA256` 为写完标签当天的字节哈希。改动任何事实、查询或答案，
 * 本用例在跑检索之前就会失败，用来证明「标签先定、算法后调」，也防止后续为了指标改题。
 *
 * 评估走生产链路 [MemoryRepository.searchRecallWithDiagnostics]（两趟分页 + 门槛 + 兜底 +
 * 向量融合），不直接调排序私有函数。数字是本地合成标注集的回归度量，不代表真实用户分布准确率；
 * 真实 embedding 下的召回效果不在本用例覆盖范围内，属未验证阻塞。
 */
class Rm240MemoryBlindHoldoutTest {

    private companion object {
        const val TOP_K = 5
        const val REPORT_DIR = "build/reports/memory-recall"
        const val RESOURCE = "memory/rm240-memory-blind.json"
        const val SCOPE = "rm240-memory-blind"

        /** 2026-12-08 写标签时资源文件的字节哈希；改了语料必须同时改这里，评审能看到 diff。 */
        const val FROZEN_SHA256 = "2d751677eed765ab4bde3eca8904092bf6d5690e157a5fae410da0a7195457c6"

        /** 2.4.0 本盲测集 Recall@5 下限。 */
        const val MIN_RECALL_AT_5 = 0.95

        /** 无答案查询误召回上限：20 条里最多 1 条（≤5%），超标即回归。 */
        const val MAX_NO_ANSWER_FALSE_POSITIVES = 1

        const val MIN_LABELED = 90
        const val EXPECTED_NO_ANSWER = 20
    }

    @kotlinx.serialization.Serializable
    private data class Fact(val id: String, val title: String, val body: String)

    @kotlinx.serialization.Serializable
    private data class Probe(val tag: String, val query: String, val answer: String? = null)

    @kotlinx.serialization.Serializable
    private data class Corpus(val facts: List<Fact> = emptyList(), val probes: List<Probe> = emptyList())

    private fun loadCorpus(): Pair<List<Fact>, List<Probe>> {
        val bytes = javaClass.classLoader!!.getResourceAsStream(RESOURCE)!!.use { it.readBytes() }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals("标注集被改动过：先冻结标签，再调算法", FROZEN_SHA256, digest)
        val corpus = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString(Corpus.serializer(), bytes.decodeToString())
        return corpus.facts to corpus.probes
    }

    @Test
    fun `rm240 frozen blind holdout meets acceptance floor`() = runBlocking {
        val (facts, probes) = loadCorpus()
        val ids = facts.map { it.id }.toSet()
        assertEquals("事实 id 必须唯一", facts.size, ids.size)
        assertTrue("标注查询必须唯一", probes.map { it.query }.toSet().size == probes.size)
        assertTrue("答案必须落在语料里", probes.filter { it.answer != null }.all { it.answer in ids })

        val labeled = probes.filter { it.answer != null }
        val unanswered = probes.filter { it.answer == null }
        assertTrue("有答案查询至少 $MIN_LABELED 条，实际 ${labeled.size}", labeled.size >= MIN_LABELED)
        assertEquals("无答案查询固定 $EXPECTED_NO_ANSWER 条", EXPECTED_NO_ANSWER, unanswered.size)
        for (required in listOf("DIRECT", "PARAPHRASE", "COLLOQUIAL", "CROSS_SESSION", "NO_ANSWER")) {
            assertTrue("缺少标签维度 $required", required in probes.map { it.tag })
        }

        val dao = FakeMemoryDAO()
        dao.upsertFiles(facts.map { fact ->
            MemoryFileEntity(
                SCOPE,
                "/topics/${fact.id}.md",
                "---\ntitle: ${fact.title}\n---\n\n- [stated] ${fact.body}",
                1_700_000_000_000L,
            )
        })
        val repository = MemoryRepository(dao)

        val rows = probes.map { probe ->
            val top5 = repository.searchRecallWithDiagnostics(SCOPE, probe.query, limit = TOP_K).files.map { it.path }
            assertTrue("结果不能超过 topK", top5.size <= TOP_K)
            val rank = probe.answer?.let { top5.indexOf("/topics/$it.md") + 1 } ?: 0
            Row(probe.tag, probe.query, probe.answer, rank, top5)
        }

        val labeledRows = rows.filter { it.answer != null }
        val hits = labeledRows.count { it.rank in 1..TOP_K }
        val recallAt5 = hits.toDouble() / labeledRows.size
        val recallAt1 = labeledRows.count { it.rank == 1 }.toDouble() / labeledRows.size
        val mrr = labeledRows.sumOf { if (it.rank in 1..TOP_K) 1.0 / it.rank else 0.0 } / labeledRows.size
        val falsePositives = rows.filter { it.answer == null && it.top5.isNotEmpty() }

        val byTag = labeledRows.groupBy { it.tag }.map { (tag, group) ->
            tag to group.count { it.rank in 1..TOP_K }
        }.toMap()

        println(
            "RM240 BLIND Recall@5=${pct(recallAt5)} Recall@1=${pct(recallAt1)} MRR=${"%.3f".format(mrr)} " +
                "noAnswerFP=${falsePositives.size}/${unanswered.size} labeled=${labeledRows.size} facts=${facts.size}",
        )
        byTag.forEach { (tag, count) ->
            val total = labeledRows.count { it.tag == tag }
            println("RM240 BLIND $tag Recall@5=$count/$total")
        }
        labeledRows.filter { it.rank !in 1..TOP_K }.forEach {
            println("RM240 BLIND MISS [${it.tag}] ${it.query} -> ${it.answer} top5=${it.top5}")
        }
        falsePositives.forEach { println("RM240 BLIND FP ${it.query} top5=${it.top5}") }

        writeReport(recallAt5, recallAt1, mrr, labeledRows.size, hits, unanswered.size, falsePositives, rows)

        assertTrue(
            "Recall@5 ${pct(recallAt5)} 低于 $MIN_RECALL_AT_5（$hits/${labeledRows.size}）",
            recallAt5 >= MIN_RECALL_AT_5,
        )
        assertTrue(
            "无答案误召回 ${falsePositives.size}/${unanswered.size} 超过 $MAX_NO_ANSWER_FALSE_POSITIVES",
            falsePositives.size <= MAX_NO_ANSWER_FALSE_POSITIVES,
        )
    }

    private data class Row(
        val tag: String,
        val query: String,
        val answer: String?,
        val rank: Int,
        val top5: List<String>,
    )

    private fun writeReport(
        recallAt5: Double,
        recallAt1: Double,
        mrr: Double,
        labeled: Int,
        hits: Int,
        noAnswerTotal: Int,
        falsePositives: List<Row>,
        rows: List<Row>,
    ) {
        val dir = File(REPORT_DIR).apply { mkdirs() }
        val json = buildString {
            appendLine("{")
            appendLine("  \"kind\": \"rm240-memory-blind-holdout\",")
            appendLine("  \"corpusSha256\": \"$FROZEN_SHA256\",")
            appendLine("  \"topK\": $TOP_K,")
            appendLine(
                "  \"overall\": {\"labeled\": $labeled, \"hits\": $hits, " +
                    "\"recallAt1\": ${num(recallAt1)}, \"recallAt5\": ${num(recallAt5)}, \"mrr\": ${num(mrr)}, " +
                    "\"noAnswerTotal\": $noAnswerTotal, \"noAnswerFalsePositive\": ${falsePositives.size}},",
            )
            appendLine("  \"rows\": [")
            append(rows.joinToString(",\n") { row ->
                "    {\"tag\": \"${row.tag}\", \"query\": \"${esc(row.query)}\", " +
                    "\"answer\": ${row.answer?.let { "\"$it\"" } ?: "null"}, \"rank\": ${row.rank}, " +
                    "\"top5\": [${row.top5.joinToString(", ") { "\"$it\"" }}]}"
            })
            appendLine()
            appendLine("  ]")
            appendLine("}")
        }
        File(dir, "rm240-memory-blind.json").writeText(json)
    }

    private fun num(value: Double): String = String.format(java.util.Locale.ROOT, "%.4f", value)

    private fun pct(value: Double): String = "${(value * 1000).roundToInt() / 10.0}%"

    private fun esc(value: String): String = value.replace("\\", "\\\\").replace("\"", "\\\"")
}
