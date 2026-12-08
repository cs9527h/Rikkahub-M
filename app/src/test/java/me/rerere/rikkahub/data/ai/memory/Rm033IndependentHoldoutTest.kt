package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import kotlin.math.roundToInt

/**
 * 2.5.0 独立盲测集：标签先写、算法后测。
 *
 * 与前六份语料零重叠：园艺 / 宠物医疗 / 通勤维修 / 个税 / 语言课 / 家用滤芯 / 租房 /
 * 手机套餐 / 露营 / 眼镜 / 车险更新 / 否定事实 / 护肤。
 * 覆盖维度：多轮延续、记忆更新与时间冲突（今年 vs 去年车险）、否定表达（没买洗碗机）、
 * 近义实体（太阳镜 vs 眼镜）、专名与型号、剩余数量、无答案查询。
 *
 * 门槛是**在看到任何结果之前**写下的（R@5 ≥ 0.85 / R@1 ≥ 0.72 / 无答案误召回 ≤ 2 of 9），
 * 不允许为了变绿下调；语料 sha256 冻结在下面，改题会在跑检索之前失败。
 */
class Rm033IndependentHoldoutTest {

    private companion object {
        const val TOP_K = 5
        const val REPORT_DIR = "build/reports/memory-recall"
        const val RESOURCE = "memory/rm033-independent-2.5.0.json"
        const val SCOPE = "rm033-independent"
        const val FROZEN_SHA256 = "9ff1b3de435259e65c7086fcf30ced0336a46f57067b67d70b9645c990e50578"
        const val MIN_RECALL_AT_5 = 0.85
        const val MIN_RECALL_AT_1 = 0.72
        const val MAX_NO_ANSWER_FALSE_POSITIVES = 2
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
    fun `independent holdout meets pre-registered floor`() = runBlocking {
        val corpus = loadCorpus()
        val ids = corpus.facts.map { it.id }.toSet()
        assertEquals("事实 id 必须唯一", corpus.facts.size, ids.size)
        assertTrue("查询必须唯一", corpus.probes.map { it.query }.toSet().size == corpus.probes.size)
        assertTrue("答案必须落在语料里", corpus.probes.all { it.answer == null || it.answer in ids })
        for (required in listOf("UPDATED", "NEGATION", "TIME", "NO_ANSWER", "REMAINING", "MODEL")) {
            assertTrue("缺少标签维度 $required", required in corpus.probes.map { it.tag })
        }

        val dao = FakeMemoryDAO()
        dao.upsertFiles(corpus.facts.map { fact ->
            MemoryFileEntity(
                SCOPE,
                "/topics/${fact.id}.md",
                "---\ntitle: ${fact.title}\n---\n\n- [stated] ${fact.body}",
                1_700_000_000_000L,
            )
        })
        val repository = MemoryRepository(dao)
        val rows = corpus.probes.map { probe ->
            val top5 = repository.searchRecallWithDiagnostics(SCOPE, probe.query, limit = TOP_K).files.map { it.path }
            Row(probe.tag, probe.query, probe.answer, probe.answer?.let { top5.indexOf("/topics/$it.md") + 1 } ?: 0, top5)
        }

        val labeled = rows.filter { it.answer != null }
        val unanswered = rows.filter { it.answer == null }
        val recallAt5 = labeled.count { it.rank in 1..TOP_K }.toDouble() / labeled.size
        val recallAt1 = labeled.count { it.rank == 1 }.toDouble() / labeled.size
        val mrr = labeled.sumOf { if (it.rank in 1..TOP_K) 1.0 / it.rank else 0.0 } / labeled.size
        val falsePositives = unanswered.filter { it.top5.isNotEmpty() }

        println(
            "RM-033 INDEPENDENT Recall@5=${pct(recallAt5)} Recall@1=${pct(recallAt1)} MRR=${"%.3f".format(mrr)} " +
                "noAnswerFP=${falsePositives.size}/${unanswered.size} labeled=${labeled.size} facts=${corpus.facts.size}",
        )
        rows.filter { it.answer != null && it.rank !in 1..TOP_K }.forEach {
            println("RM-033 INDEPENDENT MISS [${it.tag}] ${it.query} -> ${it.answer} top5=${it.top5}")
        }
        falsePositives.forEach { println("RM-033 INDEPENDENT FP ${it.query} top5=${it.top5}") }

        assertTrue("Recall@5 低于 85%: ${pct(recallAt5)}", recallAt5 >= MIN_RECALL_AT_5)
        assertTrue("Recall@1 低于 72%: ${pct(recallAt1)}", recallAt1 >= MIN_RECALL_AT_1)
        assertTrue("无答案误召回超过上限", falsePositives.size <= MAX_NO_ANSWER_FALSE_POSITIVES)
        writeReport(recallAt5, recallAt1, mrr, labeled.size, unanswered.size, falsePositives.size, rows)
    }

    private fun pct(value: Double) = "${(value * 100).roundToInt()}%"

    private fun writeReport(
        recallAt5: Double,
        recallAt1: Double,
        mrr: Double,
        labeled: Int,
        unanswered: Int,
        falsePositives: Int,
        rows: List<Row>,
    ) {
        val dir = java.io.File(REPORT_DIR).apply { mkdirs() }
        val payload = buildString {
            appendLine("{")
            appendLine("  \"corpus\": \"$RESOURCE\",")
            appendLine("  \"sha256\": \"$FROZEN_SHA256\",")
            appendLine("  \"recallAt5\": ${"%.4f".format(recallAt5)},")
            appendLine("  \"recallAt1\": ${"%.4f".format(recallAt1)},")
            appendLine("  \"mrr\": ${"%.4f".format(mrr)},")
            appendLine("  \"labeled\": $labeled, \"unanswered\": $unanswered, \"falsePositives\": $falsePositives,")
            appendLine("  \"rows\": [")
            append(rows.joinToString(",\n") { row ->
                "    {\"tag\": \"${row.tag}\", \"query\": ${json(row.query)}, \"rank\": ${row.rank}, \"top5\": ${json(row.top5.joinToString("|"))}}"
            })
            appendLine()
            appendLine("  ]")
            append("}")
        }
        java.io.File(dir, "rm033-independent-2.5.0.json").writeText(payload)
    }

    private fun json(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private data class Row(val tag: String, val query: String, val answer: String?, val rank: Int, val top5: List<String>)
}
