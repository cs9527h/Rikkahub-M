package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.ai.memory.legacy.LegacyRecallEngine
import me.rerere.rikkahub.data.model.MemoryFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.roundToInt

/**
 * RM-033 / RM-038 第三份独立留出集（holdout）。
 *
 * 与现有两份语料**无重叠**：
 * - [MemoryRecallEvalTest] 是应用开发主题（Kotlin/Room/发版…）的合成集；
 * - [IndependentMemoryRecallHoldoutTest] 是场馆/渡船/苗圃主题；
 * - 本集是户外露营、厨房、家居养护主题，事实、问法、干扰项都重新编写。
 *
 * 本集**不参与任何同义表调参**：代码里不存在「某条测试查询 → 某组同义词」的硬编码映射，
 * 扩展词只来自引擎内置的通用同义组。指标在同一份语料上跑当前引擎与真实旧引擎
 * （[LegacyRecallEngine]，1156fe70 逐字副本）两组对照，结果写入
 * `build/reports/memory-recall/hybrid-holdout.json`，由 CI 产物收集。
 */
class MemoryRecallHybridHoldoutTest {

    private data class Fact(val id: String, val title: String, val body: String)
    private enum class Kind { PARAPHRASE, DISTRACTOR, NO_ANSWER }
    private data class Probe(val kind: Kind, val query: String, val answer: String?)

    private companion object {
        const val TOP_K = 5
        const val REPORT_DIR = "build/reports/memory-recall"

        val corpus = listOf(
            Fact("camping-stove", "露营卡式炉", "卡式炉气罐要竖直放在通风处，远离帐篷布料，用完先关气阀再关火。"),
            Fact("camping-tent", "帐篷搭建", "内帐先用地钉固定四角，再撑帐杆，防雨幕朝外拉开压牢。"),
            Fact("coffee-grinder", "手冲磨豆机", "浅烘豆磨到中细格，九十二度热水闷蒸三十秒再分段注水。"),
            Fact("tea-kettle", "陶壶煮水", "陶壶烧水别装满，沸后转小火，避免茶汤翻滚溢出。"),
            Fact("bicycle-tire", "自行车补胎", "内胎漏气处打磨后涂胶，贴补丁按压一分钟再装车。"),
            Fact("bicycle-chain", "自行车链条", "链条每百公里上一次油，擦去多余油避免沾灰。"),
            Fact("window-clean", "窗户擦洗", "先掸掉窗框灰尘，再用兑了白醋的抹布擦玻璃，最后刮干。"),
            Fact("rug-wash", "地毯除渍", "液体污渍先用干布吸压，不要来回搓，再用中性泡沫干洗剂。"),
            Fact("cat-litter", "猫砂清理", "结团猫砂每天铲两次，底盆每周冲洗晾干后再铺新砂。"),
            Fact("dog-walk", "遛狗牵引", "小区里牵短牵引绳，避让骑行者，粪便随手捡走。"),
            Fact("tomato-plant", "番茄盆栽", "番茄苗长到开花后要搭支架，侧芽定期抹掉利于结果。"),
            Fact("herb-dry", "香草晾晒", "薄荷迷迭香扎成小束倒挂在阴凉通风处，干透后搓叶存罐。"),
            Fact("book-shelf", "书架整理", "厚重的书放下层，竖放留出一指空隙方便取放。"),
            Fact("cable-box", "线缆收纳", "电源线按设备捆扎贴标签，适配器单独放在配件盒里。"),
        )

        val probes = listOf(
            Probe(Kind.PARAPHRASE, "露营的时候气罐怎么摆才安全", "camping-stove"),
            Probe(Kind.PARAPHRASE, "帐篷搭起来先做哪一步", "camping-tent"),
            Probe(Kind.PARAPHRASE, "浅焙豆子手冲要磨多细、水温多少", "coffee-grinder"),
            Probe(Kind.PARAPHRASE, "陶壶烧水为什么不能灌太满", "tea-kettle"),
            Probe(Kind.PARAPHRASE, "内胎扎了补丁该怎么贴", "bicycle-tire"),
            Probe(Kind.PARAPHRASE, "链条怎么保养不容易生锈", "bicycle-chain"),
            Probe(Kind.PARAPHRASE, "玻璃上的水渍怎么擦不留印", "window-clean"),
            Probe(Kind.PARAPHRASE, "地毯上洒了饮料怎么处理", "rug-wash"),
            Probe(Kind.PARAPHRASE, "猫砂盆多久清理一次", "cat-litter"),
            Probe(Kind.PARAPHRASE, "带狗在小区走路要注意什么", "dog-walk"),
            Probe(Kind.PARAPHRASE, "番茄苗长高之后要做什么", "tomato-plant"),
            Probe(Kind.PARAPHRASE, "香草怎么长期保存", "herb-dry"),
            Probe(Kind.PARAPHRASE, "书架底层适合放什么书", "book-shelf"),
            Probe(Kind.PARAPHRASE, "一堆电线怎么整理才不乱", "cable-box"),
            Probe(Kind.DISTRACTOR, "炉具用完先关掉什么", "camping-stove"),
            Probe(Kind.DISTRACTOR, "帐杆是怎么撑起来的", "camping-tent"),
            Probe(Kind.DISTRACTOR, "磨豆机用什么温度的水", "coffee-grinder"),
            Probe(Kind.DISTRACTOR, "内胎补丁按压多久", "bicycle-tire"),
            Probe(Kind.DISTRACTOR, "擦玻璃用什么抹布", "window-clean"),
            // ASCII 子串陷阱：art 不应命中 cart，单独的英文短词不能造成误召回。
            Probe(Kind.NO_ANSWER, "Art?", null),
            Probe(Kind.NO_ANSWER, "微波炉买多大功率够用", null),
            Probe(Kind.NO_ANSWER, "手机电池自己怎么换", null),
            Probe(Kind.NO_ANSWER, "附近哪家面馆最好吃", null),
            Probe(Kind.NO_ANSWER, "打印机卡纸怎么拆开", null),
            Probe(Kind.NO_ANSWER, "What is the best route to the airport?", null),
            Probe(Kind.NO_ANSWER, "洗衣机容量怎么挑", null),
        )
    }

    private fun Fact.toMemoryFile(): MemoryFile = MemoryFile(
        path = "/topics/$id.md",
        content = "---\ntitle: $title\ndescription: $title\n---\n\n- [stated] $body",
        updatedAt = 1_700_000_000_000L,
    )

    private data class ProbeRow(
        val kind: String,
        val query: String,
        val answer: String?,
        val top5: List<String>,
        val rank: Int,
    )

    private data class Metrics(
        val group: String,
        val labeled: Int,
        val hits: Int,
        val recallAt1: Double,
        val recallAt5: Double,
        val mrr: Double,
        val noAnswerTotal: Int,
        val noAnswerFalsePositive: Int,
        val noAnswerFalsePositiveRate: Double,
        val latencyP50Ms: Double,
        val latencyP95Ms: Double,
        val rows: List<ProbeRow>,
    )

    @Test
    fun `independent holdout measures current vs legacy and writes report`() {
        val files = corpus.map { it.toMemoryFile() }
        val labeled = probes.filter { it.answer != null }
        val unanswered = probes.filter { it.answer == null }

        val current = evaluate("current", files, labeled, unanswered)
        val legacy = evaluate("legacy-1156fe70", files, labeled, unanswered)

        println(
            "RM-033/038 holdout current Recall@5=${percent(current.recallAt5)} Recall@1=${percent(current.recallAt1)} " +
                "MRR=${"%.3f".format(current.mrr)} noAnswerFP=${current.noAnswerFalsePositive}/${current.noAnswerTotal} " +
                "p50=${current.latencyP50Ms}ms p95=${current.latencyP95Ms}ms",
        )
        println(
            "RM-033/038 holdout legacy  Recall@5=${percent(legacy.recallAt5)} Recall@1=${percent(legacy.recallAt1)} " +
                "MRR=${"%.3f".format(legacy.mrr)} noAnswerFP=${legacy.noAnswerFalsePositive}/${legacy.noAnswerTotal}",
        )

        writeReport(current, legacy)

        // 严格闸门：无答案查询一条都不能误召回。
        val falsePositives = current.rows.filter { row -> row.answer == null && row.top5.isNotEmpty() }
        falsePositives.forEach { row ->
            val candidates = MemoryRecallEngine.rank(files, MemoryRecallEngine.analyze(row.query), TOP_K)
            println(
                "RM-033/038 noAnswer-FP 「${row.query}」→ ${row.top5} " +
                    candidates.joinToString(" | ") { "stage=${it.stage} score=${it.score} ${it.reasons.joinToString(",")}" },
            )
        }
        assertEquals(
            "无答案查询不应产生任何召回：" + falsePositives.joinToString("；") { "${it.query}→${it.top5}" },
            0,
            current.noAnswerFalsePositive,
        )
        // 当前引擎在同一留出集上不应比真实旧引擎退化。
        assertTrue(
            "Recall@5 退化：current ${percent(current.recallAt5)} < legacy ${percent(legacy.recallAt5)}",
            current.recallAt5 >= legacy.recallAt5,
        )
        assertTrue(
            "Recall@1 退化：current ${percent(current.recallAt1)} < legacy ${percent(legacy.recallAt1)}",
            current.recallAt1 >= legacy.recallAt1,
        )
    }

    private fun evaluate(
        group: String,
        files: List<MemoryFile>,
        labeled: List<Probe>,
        unanswered: List<Probe>,
    ): Metrics {
        val rows = probes.map { probe ->
            val top5 = when (group) {
                "current" -> MemoryRecallEngine.rank(files, MemoryRecallEngine.analyze(probe.query), TOP_K)
                    .map { it.file.path }
                else -> LegacyRecallEngine.rank(files, LegacyRecallEngine.analyze(probe.query), TOP_K)
                    .map { it.file.path }
            }
            val rank = probe.answer?.let { top5.indexOf("/topics/$it.md") + 1 } ?: 0
            ProbeRow(probe.kind.name, probe.query, probe.answer, top5, rank)
        }
        val labeledRows = rows.filter { it.answer != null }
        val hits = labeledRows.count { it.rank in 1..TOP_K }
        val top1 = labeledRows.count { it.rank == 1 }
        val mrr = labeledRows.sumOf { if (it.rank in 1..TOP_K) 1.0 / it.rank else 0.0 } / labeledRows.size
        val fp = unanswered.count { probe ->
            rows.first { it.query == probe.query }.top5.isNotEmpty()
        }
        val latencies = latencySamples(files)
        return Metrics(
            group = group,
            labeled = labeledRows.size,
            hits = hits,
            recallAt1 = top1.toDouble() / labeledRows.size,
            recallAt5 = hits.toDouble() / labeledRows.size,
            mrr = mrr,
            noAnswerTotal = unanswered.size,
            noAnswerFalsePositive = fp,
            noAnswerFalsePositiveRate = if (unanswered.isEmpty()) 0.0 else fp.toDouble() / unanswered.size,
            latencyP50Ms = percentile(latencies, 0.50),
            latencyP95Ms = percentile(latencies, 0.95),
            rows = rows,
        )
    }

    /** 重复跑一批查询，采样单次检索耗时（毫秒），用于 p50/p95。 */
    private fun latencySamples(files: List<MemoryFile>): List<Double> {
        val queries = probes.map { it.query }.distinct()
        val samples = ArrayList<Double>(queries.size * 3)
        repeat(3) {
            for (query in queries) {
                val start = System.nanoTime()
                MemoryRecallEngine.rank(files, MemoryRecallEngine.analyze(query), TOP_K)
                samples += (System.nanoTime() - start) / 1_000_000.0
            }
        }
        return samples.sorted()
    }

    private fun percentile(sorted: List<Double>, quantile: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val index = (quantile * (sorted.size - 1)).roundToInt().coerceIn(0, sorted.size - 1)
        return sorted[index]
    }

    private fun writeReport(current: Metrics, legacy: Metrics) {
        val dir = File(REPORT_DIR).apply { mkdirs() }
        fun metricsJson(m: Metrics) = buildString {
            appendLine("    {")
            appendLine("      \"group\": \"${m.group}\",")
            appendLine("      \"labeled\": ${m.labeled},")
            appendLine("      \"hits\": ${m.hits},")
            appendLine("      \"recallAt1\": ${num(m.recallAt1)},")
            appendLine("      \"recallAt5\": ${num(m.recallAt5)},")
            appendLine("      \"mrr\": ${num(m.mrr)},")
            appendLine("      \"noAnswerTotal\": ${m.noAnswerTotal},")
            appendLine("      \"noAnswerFalsePositive\": ${m.noAnswerFalsePositive},")
            appendLine("      \"noAnswerFalsePositiveRate\": ${num(m.noAnswerFalsePositiveRate)},")
            appendLine("      \"latencyP50Ms\": ${num(m.latencyP50Ms)},")
            appendLine("      \"latencyP95Ms\": ${num(m.latencyP95Ms)},")
            appendLine("      \"rows\": [")
            append(m.rows.joinToString(",\n") { row ->
                "        {\"kind\": \"${escape(row.kind)}\", \"query\": \"${escape(row.query)}\", " +
                    "\"answer\": ${row.answer?.let { "\"${escape(it)}\"" } ?: "null"}, " +
                    "\"top5\": [${row.top5.joinToString(", ") { "\"${escape(it)}\"" }}], \"rank\": ${row.rank}}"
            })
            appendLine()
            appendLine("      ]")
            append("    }")
        }
        val json = buildString {
            appendLine("{")
            appendLine("  \"kind\": \"independent-holdout-third-corpus\",")
            appendLine("  \"note\": \"第三份独立留出集，与合成集/场馆渡船集无重叠；不含针对测试查询的硬编码同义词映射\",")
            appendLine("  \"topK\": $TOP_K,")
            appendLine("  \"groups\": [")
            append(metricsJson(current))
            appendLine(",")
            append(metricsJson(legacy))
            appendLine()
            appendLine("  ]")
            appendLine("}")
        }
        File(dir, "hybrid-holdout.json").writeText(json)
    }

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
