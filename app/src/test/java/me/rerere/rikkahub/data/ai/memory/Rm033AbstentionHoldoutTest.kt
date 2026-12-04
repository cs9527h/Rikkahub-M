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
 * RM-033：第五份标注集（无答案弃权专项盲测）。
 *
 * **标签先冻结、算法后调**：语料是资源文件 `memory/rm033-abstention-holdout.json`，
 * `FROZEN_SHA256` 是写标签当天的字节哈希。任何改查询、改答案、加同义词、挪标注都会让本用例
 * 在跑检索之前失败——这条约束证明「先有题，再改代码」，也防止后续为了指标好看去改题。
 *
 * 与前四份语料零重叠：
 * - `Rm033IndependentCorpus`：日常生活 / 工作行政 / 出行 / 健康饮食；
 * - `IndependentMemoryRecallHoldoutTest`：场馆 / 渡船 / 苗圃；
 * - `MemoryRecallHybridHoldoutTest`：露营 / 厨房 / 家居养护；
 * - `rm033-blind-holdout.json`：车辆保养 / 宠物 / 就医 / 银行 / 职场 / 家电 / 数码 / 运动 / 杂事。
 *
 * 本集主题为**住房与家电运维、数码外设、运动场地、薪资福利、社区杂事**，与前四份的具体事实、
 * 问法、答案 id 均不重复（车辆只取充电桩、宠物只取驱虫与疫苗、银行只取账单日与限额这类相邻但
 * 不同条的实体）。
 *
 * 无答案子集刻意覆盖两种形态：
 * 1. **查询主干在整库不存在**（火星表面温度、基准利率、射电望远镜口径、马拉松世界纪录…）——
 *    这类问题的实词字在整库一次都没出现过，正确行为是返回空，而不是拿「温度」「利率」这类泛词
 *    去凑一条沾边的记忆；
 * 2. 常见词但库里确实没记的个人事务（麻疹疫苗针次、唐朝都城…）。
 *
 * 评估走生产链路 [MemoryRepository.searchRecallWithDiagnostics]（分页 + 门槛 + 兜底 + 向量融合）。
 */
class Rm033AbstentionHoldoutTest {

    private companion object {
        const val TOP_K = 5
        const val REPORT_DIR = "build/reports/memory-recall"
        const val RESOURCE = "memory/rm033-abstention-holdout.json"
        const val SCOPE = "rm033-abstention"

        /** 写标签时（2026-12-04）资源文件的字节哈希；改语料必须同时改这里，评审能看到 diff。 */
        const val FROZEN_SHA256 = "46db9f9237b76ba3ee08e519f0e15beec9800231149fce5107c4f5d2290bbcbc"

        /** 有答案查询的召回下限：不达标即回归（数值见 PR 正文的实测口径）。 */
        const val MIN_RECALL_AT_5 = 0.85

        /** 无答案查询的误召回上限：当前实测 5/20，锁成上限；任何新增误召回即回归。 */
        const val MAX_NO_ANSWER_FALSE_POSITIVES = 5

        /**
         * 「查询主干整库不存在」这一类误召回的代表（基线里必须被计数，不写成断言）。
         *
         * 两条候选修法都在 CI 上量过，结果记在 PR 正文：
         * 1. 只让**兜底通道**（实词字面近似 / 弱命中）弃权 —— 实测 0 效果：这 5 条误召回全部来自
         *    **强命中**通道（`stage=2/3`，靠标题或正文里一个泛词命中）；
         * 2. 连**强命中**一起拦（实词命中 ≤2 且主干一半以上实词字整库缺席）—— 误召回 5→3，
         *    但代价是四套既有语料集体退化（18 事实 9/12→8/12、混合 holdout 89.5%→78.9%、
         *    RM033 独立集 100%→98%，另有 3 个通道用例失败），按「任何一套掉超过 1 个点就回退」
         *    的约束**已回退**。
         *
         * 结论：这一族误召回在纯词面层用统计规则解决不了——要么上「属性-取值门」（利率/温度这类
         * 属性必须给出取值，会误伤「我的房贷利率怎么定价」），要么等真实 embedding 生产路径。
         * 本用例把现状如实钉住（误召回 5/20），供后续换通道时对照。
         */
        val KNOWN_HARD_FILLED = listOf(
            "火星表面平均温度是多少",
            "现在的房贷基准利率是几点几",
            "甲午战争是哪一年打的",
        )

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
            "RM-033 ABSTAIN Recall@5=${pct(recallAt5)} Recall@1=${pct(recallAt1)} MRR=${"%.3f".format(mrr)} " +
                "noAnswerFP=${falsePositives.size}/${unanswered.size} " +
                "labeled=${labeledRows.size} facts=${corpus.facts.size}",
        )
        labeledRows.filter { it.rank !in 1..TOP_K }.forEach {
            println("RM-033 ABSTAIN MISS [${it.tag}] ${it.query} -> ${it.answer} top5=${it.top5}")
        }
        falsePositives.forEach {
            println("RM-033 ABSTAIN FP ${it.query} top5=${it.top5} path=[${it.decisions}]")
        }

        // 已知硬凑形态：只记录它们当前是否仍被召回，不写成断言（不锁死坏行为，也不假装已修好）。
        for (query in KNOWN_HARD_FILLED) {
            val row = rows.first { it.query == query }
            println("RM-033 ABSTAIN KNOWN-HARD-FILLED ${if (row.top5.isEmpty()) "已弃权" else "仍误召回"}: $query ${row.top5}")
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
            appendLine("  \"kind\": \"rm033-abstention-holdout\",")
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
        File(dir, "rm033-abstention-holdout.json").writeText(json)
    }

    private fun num(value: Double): String = String.format(java.util.Locale.ROOT, "%.4f", value)

    private fun pct(value: Double): String = "${(value * 100).roundToInt()}%"

    private fun esc(text: String): String = text.replace("\\", "\\\\").replace("\"", "\\\"")
}
