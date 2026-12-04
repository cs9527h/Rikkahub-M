package me.rerere.rikkahub.data.ai.memory
import kotlinx.coroutines.runBlocking

import me.rerere.rikkahub.data.model.MemoryFile
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.roundToInt

/**
 * RM-038：关键词 vs 本地确定性向量混合的召回对照。
 *
 * 语料与探针为新编写，不与 [MemoryRecallEvalTest]、[IndependentMemoryRecallHoldoutTest]、
 * [MemoryRecallHybridHoldoutTest] 三份既有留出集重叠。本用例只回答一个问题：在同一份语料、
 * 同一批探针上，接入本地哈希向量后 Recall@5 / 无答案误召回相比纯关键词是增益还是退化。
 *
 * 如实说明：[LocalDeterministicEmbeddingProvider] 是词面哈希向量，**不是神经 embedding**；
 * 这里的「混合增益」不能写成语义向量收益。真实远端/本地神经 embedding 服务在仓库中尚不存在，
 * 属外部阻塞。
 */
class Rm038HybridBenchmarkTest {

    private data class Fact(val id: String, val title: String, val body: String)
    private enum class Kind { PARAPHRASE, DISTRACTOR, NO_ANSWER }
    private data class Probe(val kind: Kind, val query: String, val answer: String?)

    private companion object {
        const val TOP_K = 5
        const val REPORT_DIR = "build/reports/memory-recall"

        val corpus = listOf(
            Fact("office-schedule", "办公排期", "项目排期用共享表格维护，会议纪要当天归档到对应项目目录。"),
            Fact("office-meeting", "会议纪要", "会议纪要要写清结论、负责人和截止时间，散会后两小时内发出。"),
            Fact("travel-expense", "差旅报销", "出差报销先贴发票，审批通过后三个工作日内到账。"),
            Fact("travel-flight", "改签退票", "航班改签优先联系出票平台，特价票退票规则以航司公告为准。"),
            Fact("finance-fund", "家庭理财", "应急金放在货币基金，剩余资金定期定额投入宽基指数基金。"),
            Fact("finance-insurance", "保险配置", "家庭先配重疾与意外险，理财型保险放在保障配齐之后再考虑。"),
            Fact("pet-cat", "猫砂清理", "结团猫砂每天铲两次，底盆每周冲洗晾干后再铺新砂。"),
            Fact("pet-dog", "遛狗牵引", "小区里牵短牵引绳避让骑行者，粪便随手捡走。"),
            Fact("run-training", "跑步训练", "每周跑三次，热身十分钟，长距离后安排一天休息恢复。"),
            Fact("run-shoes", "跑鞋更换", "跑鞋累计跑满六百公里就更换，缓震衰减后容易伤膝。"),
            Fact("movie-note", "追剧记录", "看完的剧在清单里打分，标记是否有续集和推荐观看顺序。"),
            Fact("movie-subtitle", "字幕设置", "双语字幕放在画面下方，字号调大后不要遮挡人物对话。"),
            Fact("plant-water", "盆栽浇水", "绿萝土表干透再浇透，冬季减少浇水频率避免烂根。"),
            Fact("plant-light", "盆栽光照", "多肉放在南向窗台，夏季正午要遮阳防止叶片晒伤。"),
        )

        val probes = listOf(
            Probe(Kind.PARAPHRASE, "团队的日程安排记在哪张表里", "office-schedule"),
            Probe(Kind.PARAPHRASE, "开完会多久之内要把纪要发出来", "office-meeting"),
            Probe(Kind.PARAPHRASE, "出差花的钱怎么报、多久能到账", "travel-expense"),
            Probe(Kind.PARAPHRASE, "特价机票想退订看什么规定", "travel-flight"),
            Probe(Kind.PARAPHRASE, "闲钱怎么安排比较稳妥", "finance-fund"),
            Probe(Kind.PARAPHRASE, "保险应该先买哪一类", "finance-insurance"),
            Probe(Kind.PARAPHRASE, "猫砂盆多久收拾一次", "pet-cat"),
            Probe(Kind.PARAPHRASE, "出门遛狗要牵好绳子吗", "pet-dog"),
            Probe(Kind.PARAPHRASE, "跑步频率怎么安排比较合理", "run-training"),
            Probe(Kind.PARAPHRASE, "跑鞋什么时候该换新的", "run-shoes"),
            Probe(Kind.PARAPHRASE, "看过的剧怎么记录评分", "movie-note"),
            Probe(Kind.PARAPHRASE, "字幕位置和大小有什么讲究", "movie-subtitle"),
            Probe(Kind.DISTRACTOR, "会议纪要里要写哪些要素", "office-meeting"),
            Probe(Kind.DISTRACTOR, "报销发票贴完走什么流程", "travel-expense"),
            Probe(Kind.DISTRACTOR, "多肉夏天要不要晒太阳", "plant-light"),
            Probe(Kind.DISTRACTOR, "绿萝多久浇一次水", "plant-water"),
            Probe(Kind.NO_ANSWER, "附近哪家火锅店排队最短", null),
            Probe(Kind.NO_ANSWER, "电动车电池怎么解锁", null),
            Probe(Kind.NO_ANSWER, "打印机墨盒型号怎么选", null),
            Probe(Kind.NO_ANSWER, "What is the capital of Norway?", null),
        )
    }

    private fun Fact.toMemoryFile(): MemoryFile = MemoryFile(
        path = "/topics/$id.md",
        content = "---\ntitle: $title\ndescription: $title\n---\n\n- [stated] $body",
        updatedAt = 1_700_000_000_000L,
    )

    private data class Metrics(
        val group: String,
        val labeled: Int,
        val hits: Int,
        val recallAt5: Double,
        val recallAt1: Double,
        val mrr: Double,
        val noAnswerTotal: Int,
        val noAnswerFalsePositive: Int,
    )

    @Test
    fun `keyword vs hybrid benchmark writes report`() = runBlocking {
        val files = corpus.map { it.toMemoryFile() }
        val provider = LocalDeterministicEmbeddingProvider()

        val keyword = evaluate("keyword-only", files, provider, useVectors = false)
        val hybrid = evaluate("hybrid-local-deterministic", files, provider, useVectors = true)

        println(
            "RM-038 keyword Recall@5=${percent(keyword.recallAt5)} Recall@1=${percent(keyword.recallAt1)} " +
                "MRR=${"%.3f".format(keyword.mrr)} noAnswerFP=${keyword.noAnswerFalsePositive}/${keyword.noAnswerTotal}",
        )
        println(
            "RM-038 hybrid  Recall@5=${percent(hybrid.recallAt5)} Recall@1=${percent(hybrid.recallAt1)} " +
                "MRR=${"%.3f".format(hybrid.mrr)} noAnswerFP=${hybrid.noAnswerFalsePositive}/${hybrid.noAnswerTotal}",
        )
        writeReport(keyword, hybrid)

        // 混合路径不得明显退化关键词路径；无答案探针一条都不能误召回。
        assertTrue(
            "混合 Recall@5 退化：${percent(hybrid.recallAt5)} < ${percent(keyword.recallAt5)}",
            hybrid.recallAt5 >= keyword.recallAt5 - 0.05,
        )
        assertTrue("混合路径无答案误召回必须为 0", hybrid.noAnswerFalsePositive == 0)
    }

    private suspend fun evaluate(
        group: String,
        files: List<MemoryFile>,
        provider: EmbeddingProvider,
        useVectors: Boolean,
    ): Metrics {
        val index = if (useVectors) {
            MemoryVectorIndex(
                files.mapNotNull { file ->
                    provider.embed(file.recallContent)?.let { file.path to MemoryVector(file.version, it) }
                }.toMap(),
            )
        } else {
            null
        }
        val rows = probes.map { probe ->
            val queryVector = provider.embed(probe.query)
            val top5 = if (useVectors && index != null && queryVector != null) {
                MemoryRecallEngine.rank(files, MemoryRecallEngine.analyze(probe.query), TOP_K, index, queryVector)
                    .map { it.file.path }
            } else {
                MemoryRecallEngine.rank(files, MemoryRecallEngine.analyze(probe.query), TOP_K)
                    .map { it.file.path }
            }
            val rank = probe.answer?.let { top5.indexOf("/topics/$it.md") + 1 } ?: 0
            Triple(probe, top5, rank)
        }
        val labeled = rows.filter { it.first.answer != null }
        val unanswered = rows.filter { it.first.answer == null }
        val hits = labeled.count { it.third in 1..TOP_K }
        val top1 = labeled.count { it.third == 1 }
        val mrr = labeled.sumOf { if (it.third in 1..TOP_K) 1.0 / it.third else 0.0 } / labeled.size
        val fp = unanswered.count { rows.first { r -> r.first.query == it.first.query }.second.isNotEmpty() }
        return Metrics(
            group = group,
            labeled = labeled.size,
            hits = hits,
            recallAt5 = hits.toDouble() / labeled.size,
            recallAt1 = top1.toDouble() / labeled.size,
            mrr = mrr,
            noAnswerTotal = unanswered.size,
            noAnswerFalsePositive = fp,
        )
    }

    private fun writeReport(keyword: Metrics, hybrid: Metrics) {
        val dir = File(REPORT_DIR).apply { mkdirs() }
        fun line(m: Metrics) = """
            |    {
            |      "group": "${m.group}",
            |      "labeled": ${m.labeled},
            |      "hits": ${m.hits},
            |      "recallAt5": ${num(m.recallAt5)},
            |      "recallAt1": ${num(m.recallAt1)},
            |      "mrr": ${num(m.mrr)},
            |      "noAnswerTotal": ${m.noAnswerTotal},
            |      "noAnswerFalsePositive": ${m.noAnswerFalsePositive}
            |    }
        """.trimMargin()
        val json = buildString {
            appendLine("{")
            appendLine("  \"kind\": \"rm038-hybrid-benchmark\",")
            appendLine("  \"note\": \"本地确定性哈希向量，不是神经 embedding；真实 embedding 服务缺失属外部阻塞\",")
            appendLine("  \"topK\": $TOP_K,")
            appendLine("  \"groups\": [")
            append(line(keyword))
            appendLine(",")
            append(line(hybrid))
            appendLine()
            appendLine("  ]")
            appendLine("}")
        }
        File(dir, "rm038-hybrid-benchmark.json").writeText(json)
    }

    private fun num(value: Double) = String.format(java.util.Locale.ROOT, "%.4f", value)
    private fun percent(value: Double) = "${(value * 1000).roundToInt() / 10.0}%"
}
