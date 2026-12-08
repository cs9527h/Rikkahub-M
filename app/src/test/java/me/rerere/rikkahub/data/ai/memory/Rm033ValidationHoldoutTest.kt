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
 * RM-033：2.4.0 独立验收集。
 *
 * 存在的意义：前五份语料都已经被用来调参（尤其是盲测集，2.4.0 轮次在它上面修过价格证据、
 * 类别冲突、期限证据），继续在它上面刷分只会过拟合。这一份是**先写标签、后跑算法**的新语料：
 * 母婴 / 摄影 / 咖啡 / 二手交易 / 证件 / 健身六个主题，与既有五份零重叠。
 *
 * 首次测量（本轮，未针对它调参）：见 `docs/perf/RM033_VALIDATION_2.4.0.md`。
 * 首轮实测 R@5 95.7%、Recall@1 93.5%、无答案误召回 4/10；门槛据此收紧到 R@5 ≥ 0.90、误召回 ≤ 4，
 * 只紧不松，且不允许为了让用例变绿去改语料（sha256 冻结在下面）。
 *
 * 冻结口径：语料以资源文件形式存放，`FROZEN_SHA256` 是写完标签当天的字节哈希。
 * 任何改动（改查询、加同义词、挪答案）都会让本用例在**跑检索之前**失败——
 * 这条约束用来证明「标签先定、算法后调」，也防止后续为了指标好看去改题。
 *
 * 评估走生产链路 [MemoryRepository.searchRecallWithDiagnostics]（两趟分页 + 门槛 + 兜底 + 向量融合），
 * 不是直接调排序私有函数。数字是本地合成标注集的回归度量，不代表真实用户分布准确率。
 */
class Rm033ValidationHoldoutTest {

    private companion object {
        const val TOP_K = 5
        const val REPORT_DIR = "build/reports/memory-recall"
        const val RESOURCE = "memory/rm033-validation-2.4.0.json"
        const val SCOPE = "rm033-validation"

        /** 写标签时（2026-12-04）资源文件的字节哈希；改了语料就必须同时改这里，评审能看到 diff。 */
        const val FROZEN_SHA256 = "eb1d656f05fd44262a68f1026db67977102ef5fab9f081f5fdf3fbd40455282a"

        /** 原计划口径：Recall@5 建议 85%。 */
        const val MIN_RECALL_AT_5 = 0.90

        /** 无答案查询的误召回上限：20 条里最多 4 条（80% 准确），超标即回归。 */
        const val MAX_NO_ANSWER_FALSE_POSITIVES = 4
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
    fun `blind holdout meets acceptance floor`() = runBlocking {
        val (facts, probes) = loadCorpus()
        val ids = facts.map { it.id }.toSet()
        assertEquals("事实 id 必须唯一", facts.size, ids.size)
        assertTrue("标注查询必须唯一", probes.map { it.query }.toSet().size == probes.size)
        assertTrue("答案必须落在语料里", probes.filter { it.answer != null }.all { it.answer in ids })

        val labeled = probes.filter { it.answer != null }
        val unanswered = probes.filter { it.answer == null }
        assertTrue("有答案查询至少 40 条，实际 ${labeled.size}", labeled.size >= 40)
        assertTrue("无答案查询不能为空", unanswered.isNotEmpty())
        for (required in listOf("PARAPHRASE", "DISTRACTOR", "COLLOQUIAL", "CROSS_SESSION", "NO_ANSWER")) {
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
        val noAnswerAccuracy = 1.0 - falsePositives.size.toDouble() / unanswered.size

        println(
            "RM-033 VALIDATION Recall@5=${pct(recallAt5)} Recall@1=${pct(recallAt1)} MRR=${"%.3f".format(mrr)} " +
                "noAnswerFP=${falsePositives.size}/${unanswered.size} labeled=${labeledRows.size} facts=${facts.size}",
        )
        rows.filter { it.answer != null && it.rank !in 1..TOP_K }.forEach {
            println("RM-033 VALIDATION MISS [${it.tag}] ${it.query} -> ${it.answer} top5=${it.top5}")
        }
        falsePositives.forEach { println("RM-033 VALIDATION FP ${it.query} top5=${it.top5}") }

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
            appendLine("  \"kind\": \"rm033-blind-holdout\",")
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
        File(dir, "rm033-validation-holdout.json").writeText(json)
    }

    private fun num(value: Double): String = String.format(java.util.Locale.ROOT, "%.4f", value)

    private fun pct(value: Double): String = "${(value * 1000).roundToInt() / 10.0}%"

    private fun esc(value: String): String = value.replace("\\", "\\\\").replace("\"", "\\\"")
}
