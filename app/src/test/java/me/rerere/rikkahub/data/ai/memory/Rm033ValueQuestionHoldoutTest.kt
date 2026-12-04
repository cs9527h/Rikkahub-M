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
 * RM-033：取值型属性问法的专项 holdout（属性-取值门自己的证据集）。
 *
 * 这个门要回答的问题是：**查询在问一个量（多少度/利率几/多久），记忆里有没有给出取值**。
 * 因此它必须证明两件事，缺一不可：
 * 1. 不误伤：问属性、记忆里**确有取值**时照常召回（本集 50 条，全部来自真实具备取值的 20 条事实）；
 * 2. 该弃权就弃权：问属性、记忆里**只有属性名没有取值**时返回空（本集 8 条无答案）。
 *
 * 标签先冻结：资源文件 `memory/rm033-value-question-holdout.json` 的字节 sha256 写死在这里，
 * 改语料会在跑检索之前失败。主题与前五份语料无重叠（热水器/物业/车/猫/保单/银行/薪资/水电）。
 */
class Rm033ValueQuestionHoldoutTest {

    private companion object {
        const val TOP_K = 5
        const val REPORT_DIR = "build/reports/memory-recall"
        const val RESOURCE = "memory/rm033-value-question-holdout.json"
        const val SCOPE = "rm033-value-question"

        /** 写标签时（2026-12-04）资源文件的字节哈希；改语料必须同时改这里，评审能看到 diff。 */
        const val FROZEN_SHA256 = "20396b890cbb00761a579dd3a79012c2d54abb6ed7a30b4d60b68a72feab8c5d"

        /** 有答案查询的召回下限：不达标即回归（数值见 PR 正文的实测口径）。 */
        const val MIN_RECALL_AT_5 = 0.80

        /** 无答案查询（问属性但库里没有取值）的误召回上限：稳定值见 PR 正文。 */
        const val MAX_NO_ANSWER_FALSE_POSITIVES = 8

    }

    @kotlinx.serialization.Serializable
    private data class Fact(val id: String, val title: String, val body: String)

    @kotlinx.serialization.Serializable
    private data class Probe(val tag: String, val query: String, val answer: String? = null)

    @kotlinx.serialization.Serializable
    private data class Corpus(val facts: List<Fact> = emptyList(), val probes: List<Probe> = emptyList())

    private fun loadCorpus(): Corpus {
        val bytes = javaClass.classLoader!!.getResourceAsStream(RESOURCE)!!.use { it.readBytes() }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals("标注集被改动过：先冻结标签，再调算法", FROZEN_SHA256, digest)
        return kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString(Corpus.serializer(), bytes.decodeToString())
    }

    @Test
    fun `abstention holdout reports recall and false positives`() = runBlocking {
        val corpus = loadCorpus()
        val ids = corpus.facts.map { it.id }.toSet()
        assertEquals("事实 id 必须唯一", corpus.facts.size, ids.size)
        assertEquals("标注查询必须唯一", corpus.probes.size, corpus.probes.map { it.query }.toSet().size)
        assertTrue("答案必须落在语料里", corpus.probes.filter { it.answer != null }.all { it.answer in ids })

        val labeled = corpus.probes.filter { it.answer != null }
        val unanswered = corpus.probes.filter { it.answer == null }
        assertTrue("有答案查询至少 40 条，实际 ${labeled.size}", labeled.size >= 40)
        assertTrue("无答案查询至少 20 条，实际 ${unanswered.size}", unanswered.size >= 20)
        for (required in listOf("PARAPHRASE", "COLLOQUIAL", "DISTRACTOR", "CROSS_SESSION", "NO_ANSWER")) {
            assertTrue("缺少标签维度 $required", required in corpus.probes.map { it.tag })
        }

        val dao = FakeMemoryDAO()
        dao.upsertFiles(
            corpus.facts.map { fact ->
                MemoryFileEntity(
                    SCOPE,
                    "/topics/${fact.id}.md",
                    "---\ntitle: ${fact.title}\n---\n\n- [stated] ${fact.body}",
                    1_700_000_000_000L,
                )
            },
        )
        val repository = MemoryRepository(dao)

        val rows = corpus.probes.map { probe ->
            val result = repository.searchRecallWithDiagnostics(SCOPE, probe.query, limit = TOP_K)
            val top5 = result.files.map { it.path }
            assertTrue("结果不能超过 topK", top5.size <= TOP_K)
            val rank = probe.answer?.let { top5.indexOf("/topics/$it.md") + 1 } ?: 0
            val decisions = result.decisions
                .filter { it.path in top5 }
                .joinToString(", ") { "${it.path}:stage=${it.stage}:score=${it.score}" }
            Row(probe.tag, probe.query, probe.answer, rank, top5, decisions)
        }

        val labeledRows = rows.filter { it.answer != null }
        val hits = labeledRows.count { it.rank in 1..TOP_K }
        val recallAt5 = hits.toDouble() / labeledRows.size
        val recallAt1 = labeledRows.count { it.rank == 1 }.toDouble() / labeledRows.size
        val mrr = labeledRows.sumOf { if (it.rank in 1..TOP_K) 1.0 / it.rank else 0.0 } / labeledRows.size
        val falsePositives = rows.filter { it.answer == null && it.top5.isNotEmpty() }

        println(
            "RM-033 VALUE Recall@5=${pct(recallAt5)} Recall@1=${pct(recallAt1)} MRR=${"%.3f".format(mrr)} " +
                "noAnswerFP=${falsePositives.size}/${unanswered.size} " +
                "labeled=${labeledRows.size} facts=${corpus.facts.size}",
        )
        labeledRows.filter { it.rank !in 1..TOP_K }.forEach {
            println("RM-033 VALUE MISS [${it.tag}] ${it.query} -> ${it.answer} top5=${it.top5}")
        }
        falsePositives.forEach {
            println("RM-033 VALUE FP ${it.query} top5=${it.top5} path=[${it.decisions}]")
        }

        assertTrue(
            "Recall@5 ${pct(recallAt5)} 低于 $MIN_RECALL_AT_5（$hits/${labeledRows.size}）",
            recallAt5 >= MIN_RECALL_AT_5,
        )
        assertTrue(
            "无答案误召回 ${falsePositives.size}/${unanswered.size} 超过 $MAX_NO_ANSWER_FALSE_POSITIVES",
            falsePositives.size <= MAX_NO_ANSWER_FALSE_POSITIVES,
        )
        writeReport(corpus, labeledRows.size, hits, recallAt1, recallAt5, mrr, unanswered.size, falsePositives, rows)
    }

    private data class Row(
        val tag: String,
        val query: String,
        val answer: String?,
        val rank: Int,
        val top5: List<String>,
        val decisions: String = "",
    )

    private fun writeReport(
        corpus: Corpus,
        labeled: Int,
        hits: Int,
        recallAt1: Double,
        recallAt5: Double,
        mrr: Double,
        noAnswerTotal: Int,
        falsePositives: List<Row>,
        rows: List<Row>,
    ) {
        val dir = File(REPORT_DIR).apply { mkdirs() }
        val json = buildString {
            appendLine("{")
            appendLine("  \"kind\": \"rm033-value-question-holdout\",")
            appendLine("  \"corpusSha256\": \"$FROZEN_SHA256\",")
            appendLine("  \"topK\": $TOP_K,")
            appendLine("  \"facts\": ${corpus.facts.size},")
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
        File(dir, "rm033-value-question-holdout.json").writeText(json)
    }

    private fun num(value: Double): String = String.format(java.util.Locale.ROOT, "%.4f", value)

    private fun pct(value: Double): String = "${(value * 100).roundToInt()}%"

    private fun esc(text: String): String = text.replace("\\", "\\\\").replace("\"", "\\\"")
}
