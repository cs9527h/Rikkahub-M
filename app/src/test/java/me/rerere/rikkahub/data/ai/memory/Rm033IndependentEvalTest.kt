package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.roundToInt

/**
 * RM-033：独立标注集上的召回准确率评测（生产检索引擎路径）。
 *
 * - 语料与问法见 [Rm033IndependentCorpus]，与 `MemoryRecallEvalTest`（应用开发合成集）、
 *   两份已有 holdout 集均无重叠；不含针对测试查询的硬编码同义词映射。
 * - 走真实生产检索链路：[MemoryRepository.searchRecallWithDiagnostics]（两趟分页 + 门槛 + 兜底），
 *   不是直接调排序私有函数。
 * - 指标：Recall@5、Recall@1、MRR@5、无答案误召回率；按标签分组明细。
 *
 * 诚实口径：这里的数字是本地合成标注集上的回归度量，**不是真实用户分布准确率**；
 * 不针对本集调参，不达建议目标时如实记录，不为凑数改阈值或加词表。
 * 混合（关键词 + 本地确定性向量）对照在 RM-038 provider 接入后于同一语料补测。
 */
class Rm033IndependentEvalTest {

    private companion object {
        const val TOP_K = 5
        const val REPORT_DIR = "build/reports/memory-recall"
        const val MIN_LABELED = 100
        const val SCOPE = "rm033-independent"
    }

    private data class ProbeRow(
        val tag: String,
        val query: String,
        val answer: String?,
        val rank: Int,
        val top5: List<String>,
        val latencyMs: Double,
    )

    @Test
    fun `independent corpus meets coverage and reports recall metrics`() = runBlocking {
        val corpus = Rm033IndependentCorpus.facts
        val probes = Rm033IndependentCorpus.probes
        val ids = corpus.map { it.id }.toSet()

        // 结构断言：事实 id 唯一；标注答案都落在语料里；查询不重复；标注规模达标。
        assertEquals(corpus.size, ids.size)
        assertTrue("标注查询必须唯一", probes.map { it.query }.toSet().size == probes.size)
        assertTrue(probes.filter { it.answer != null }.all { it.answer in ids })
        val labeled = probes.filter { it.answer != null }
        val unanswered = probes.filter { it.answer == null }
        assertTrue("标注有答案查询至少 $MIN_LABELED 条，实际 ${labeled.size}", labeled.size >= MIN_LABELED)
        assertTrue("无答案查询不为空：${unanswered.size}", unanswered.isNotEmpty())
        // 覆盖维度必须齐全
        val tags = labeled.map { it.tag }.toSet()
        for (required in listOf("PARAPHRASE", "DISTRACTOR", "COLLOQUIAL", "CROSS_SESSION")) {
            assertTrue("缺少标签维度 $required", required in tags)
        }

        val dao = FakeMemoryDAO()
        dao.upsertFiles(corpus.map { fact ->
            MemoryFileEntity(
                SCOPE,
                "/topics/${fact.id}.md",
                "---\ntitle: ${fact.title}\n---\n\n- [stated] ${fact.body}",
                1_700_000_000_000L,
            )
        })
        val repository = MemoryRepository(dao)
        probes.forEach { repository.searchRecallWithDiagnostics(SCOPE, it.query, limit = TOP_K) }

        val rows = probes.map { probe ->
            val start = System.nanoTime()
            val result = repository.searchRecallWithDiagnostics(SCOPE, probe.query, limit = TOP_K)
            val latency = (System.nanoTime() - start) / 1_000_000.0
            val top5 = result.files.map { it.path }
            val rank = probe.answer?.let { top5.indexOf("/topics/$it.md") + 1 } ?: 0
            assertTrue(top5.size <= TOP_K)
            ProbeRow(probe.tag, probe.query, probe.answer, rank, top5, latency)
        }

        val labeledRows = rows.filter { it.answer != null }
        val hits = labeledRows.count { it.rank in 1..TOP_K }
        val recallAt5 = hits.toDouble() / labeledRows.size
        val recallAt1 = labeledRows.count { it.rank == 1 }.toDouble() / labeledRows.size
        val mrr = labeledRows.sumOf { if (it.rank in 1..TOP_K) 1.0 / it.rank else 0.0 } / labeledRows.size
        val falsePositives = unanswered.count { probe ->
            rows.first { it.query == probe.query }.top5.isNotEmpty()
        }
        val noAnswerAccuracy = if (unanswered.isEmpty()) 1.0 else 1.0 - falsePositives.toDouble() / unanswered.size
        val latencies = rows.map { it.latencyMs }.sorted()
        val p50 = percentile(latencies, 0.50)
        val p95 = percentile(latencies, 0.95)

        val byTag = labeledRows.groupBy { it.tag }.map { (tag, group) ->
            tag to TagMetric(
                labeled = group.size,
                hits = group.count { it.rank in 1..TOP_K },
                recallAt5 = group.count { it.rank in 1..TOP_K }.toDouble() / group.size,
            )
        }.toMap()

        println(
            "RM-033 INDEPENDENT Recall@5=${percent(recallAt5)} Recall@1=${percent(recallAt1)} " +
                "MRR=${"%.3f".format(mrr)} noAnswerAccuracy=${percent(noAnswerAccuracy)} " +
                "noAnswerFP=$falsePositives/${unanswered.size} labeled=${labeledRows.size} facts=${corpus.size} " +
                "p50Ms=${num(p50)} p95Ms=${num(p95)}",
        )
        byTag.forEach { (tag, metric) ->
            println("RM-033 INDEPENDENT $tag Recall@5=${percent(metric.recallAt5)} (${metric.hits}/${metric.labeled})")
        }

        writeReport(
            overall = OverallMetric(
                labeled = labeledRows.size,
                hits = hits,
                recallAt1 = recallAt1,
                recallAt5 = recallAt5,
                mrr = mrr,
                noAnswerTotal = unanswered.size,
                noAnswerFalsePositive = falsePositives,
                noAnswerAccuracy = noAnswerAccuracy,
                latencyP50Ms = p50,
                latencyP95Ms = p95,
            ),
            byTag = byTag,
            rows = rows,
        )
    }

    private data class TagMetric(val labeled: Int, val hits: Int, val recallAt5: Double)

    private data class OverallMetric(
        val labeled: Int,
        val hits: Int,
        val recallAt1: Double,
        val recallAt5: Double,
        val mrr: Double,
        val noAnswerTotal: Int,
        val noAnswerFalsePositive: Int,
        val noAnswerAccuracy: Double,
        val latencyP50Ms: Double,
        val latencyP95Ms: Double,
    )

    private fun writeReport(overall: OverallMetric, byTag: Map<String, TagMetric>, rows: List<ProbeRow>) {
        val dir = File(REPORT_DIR).apply { mkdirs() }
        val json = buildString {
            appendLine("{")
            appendLine("  \"kind\": \"rm033-independent-corpus\",")
            appendLine("  \"note\": \"手写独立标注集，与应用开发合成集及两份 holdout 无重叠；不含查询到同义词的硬编码映射；数字为本地合成集回归度量，不代表真实用户分布准确率\",")
            appendLine("  \"topK\": $TOP_K,")
            appendLine("  \"overall\": {")
            appendLine("    \"labeled\": ${overall.labeled},")
            appendLine("    \"hits\": ${overall.hits},")
            appendLine("    \"recallAt1\": ${num(overall.recallAt1)},")
            appendLine("    \"recallAt5\": ${num(overall.recallAt5)},")
            appendLine("    \"mrr\": ${num(overall.mrr)},")
            appendLine("    \"noAnswerTotal\": ${overall.noAnswerTotal},")
            appendLine("    \"noAnswerFalsePositive\": ${overall.noAnswerFalsePositive},")
            appendLine("    \"noAnswerAccuracy\": ${num(overall.noAnswerAccuracy)},")
            appendLine("    \"latencyP50Ms\": ${num(overall.latencyP50Ms)},")
            appendLine("    \"latencyP95Ms\": ${num(overall.latencyP95Ms)}")
            appendLine("  },")
            appendLine("  \"byTag\": {")
            append(byTag.entries.joinToString(",\n") { (tag, m) ->
                "    \"${escape(tag)}\": {\"labeled\": ${m.labeled}, \"hits\": ${m.hits}, \"recallAt5\": ${num(m.recallAt5)}}"
            })
            appendLine()
            appendLine("  },")
            appendLine("  \"rows\": [")
            append(rows.joinToString(",\n") { row ->
                "    {\"tag\": \"${escape(row.tag)}\", \"query\": \"${escape(row.query)}\", " +
                    "\"answer\": ${row.answer?.let { "\"${escape(it)}\"" } ?: "null"}, " +
                    "\"rank\": ${row.rank}, \"top5\": [${row.top5.joinToString(", ") { "\"${escape(it)}\"" }}]}"
            })
            appendLine()
            appendLine("  ]")
            appendLine("}")
        }
        File(dir, "rm033-independent.json").writeText(json)
    }

    private fun percentile(sorted: List<Double>, quantile: Double): Double =
        sorted[(quantile * sorted.lastIndex).roundToInt()]

    private fun num(value: Double): String = String.format(java.util.Locale.ROOT, "%.4f", value)
    private fun percent(value: Double) = "${(value * 1000).roundToInt() / 10.0}%"

    private fun escape(value: String): String = buildString {
        for (ch in value) when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
        }
    }
}
