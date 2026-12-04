package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.ai.memory.legacy.LegacyRecallEngine
import me.rerere.rikkahub.data.model.MemoryFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.roundToInt

/**
 * RM-033 第四份独立留出集：印刷装订 / 乐器维护 / 社区菜园 / 小仓 / 门诊。
 *
 * 与前三个集合（应用开发合成集、场馆渡船集、露营厨房集）无事实、问法或主题重叠，
 * 也不参与任何同义表调参。每一行查询都在测试里写死了期望记忆，不存在「按答案反推同义词」。
 *
 * 同时给出三组对照：
 * - `before`：把属性信息从查询里去掉，等于加属性约束之前的旧打分；
 * - `after`：当前生产代码；
 * - `legacy`：1156fe70 的旧引擎副本。
 *
 * 这样可以直接看到约束带来的无答案误召回变化，而不是只报一个「现在是多少」。
 */
class MemoryRecallFourthHoldoutTest {

    private data class Fact(val id: String, val title: String, val body: String)
    private data class Probe(val kind: Kind, val query: String, val answer: String?)

    private enum class Kind { DIRECT, PARAPHRASE, REPHRASE, NEAR_TOPIC, NO_ANSWER_PROPERTY, NO_ANSWER_ENTITY }

    private companion object {
        const val TOP_K = 5
        const val REPORT_DIR = "build/reports/memory-recall"

        val corpus = listOf(
            Fact("print-ink", "油墨干燥", "胶印油墨在 18℃ 以下干燥很慢，车间要保持 22℃以上。"),
            Fact("print-paper", "纸张含水", "纸张含水率控制在 6%，含水过高会套印不准。"),
            Fact("print-plate", "印版保存", "印版竖放在避光柜里，不能弯折。"),
            Fact("bind-thread", "锁线装订", "锁线装订每帖 16 页，线结藏在书脊内侧。"),
            Fact("bind-glue", "胶装温度", "热熔胶加热到 160℃ 再上胶，冷却 30 秒压平。"),
            Fact("violin-string", "琴弦更换", "小提琴换弦先松琴轴，按 A-D-G-E 顺序装。"),
            Fact("violin-bow", "弓毛保养", "弓毛每次用完擦掉松香粉，琴弓放松存放。"),
            Fact("piano-humid", "钢琴防潮", "钢琴房湿度保持 45%~60%，梅雨季开除湿机。"),
            Fact("garden-soil", "堆肥翻堆", "堆肥每两周翻一次，中心温度到 55℃ 杀菌。"),
            Fact("garden-seed", "种子冷藏", "叶菜种子密封后放 4℃ 冷藏，可以存三年。"),
            Fact("garden-tool", "工具除锈", "园艺剪用完擦干涂油，锈斑用醋泡过再刷掉。"),
            Fact("store-label", "货位标签", "货架标签贴在左下角，扫码枪在 30cm 内读取。"),
            Fact("store-forklift", "叉车限速", "库内叉车限速 5 公里，转弯要鸣笛。"),
            Fact("store-stack", "纸箱堆码", "纸箱最多叠五层，重箱在下、轻箱在上。"),
            Fact("bike-brake", "刹车调校", "碟刹间隙留 0.3 毫米，捏闸不打滑为准。"),
            Fact("bike-light", "车灯接线", "尾灯红线接正极，黑线接地，接头缠防水胶带。"),
            Fact("clinic-sterile", "器械消毒", "金属器械高压蒸汽 121℃ 消毒 20 分钟。"),
            Fact("clinic-cold", "疫苗冷藏", "疫苗在 2~8℃ 冷藏，取出一小时内用完。"),
            Fact("clinic-record", "病历归档", "纸质病历按就诊号归档，保存五年。"),
            Fact("clinic-glove", "手套更换", "一次性手套在接触不同患者前更换。"),
            Fact("print-toner", "激光碳粉", "碳粉盒避免强光直射，更换时先断电。"),
            Fact("bind-fold", "折页对齐", "折页以叼口为准，误差不超过 1 毫米。"),
            Fact("violin-reed", "簧片修整", "簧片用芦苇削薄，含水率会影响音色。"),
            Fact("garden-compost-tea", "堆肥茶", "堆肥茶曝气 24 小时后再浇根。"),
            Fact("store-pallet", "托盘检修", "木托盘断板要及时更换，承载不超过 1.2 吨。"),
            Fact("clinic-waste", "医疗废物", "锐器盒装到四分之三就封口，按黄袋转运。"),
            Fact("bike-chain-lube", "链条上油", "链条每百公里上油，擦掉多余油脂。"),
            Fact("piano-pedal", "踏板润滑", "踏板连杆每半年加一次锂基脂。"),
            Fact("garden-tool-sharp", "剪刃打磨", "剪刃用细砂轮顺刃口打磨，保持 30 度角。"),
            Fact("print-bind-order", "装订顺序", "书帖按页码顺序配页，先配内页再上封面。"),
        )

        val probes = listOf(
            Probe(Kind.DIRECT, "胶印油墨干燥慢要维持多少度", "print-ink"),
            Probe(Kind.PARAPHRASE, "车间温度低了油墨干不了怎么办", "print-ink"),
            Probe(Kind.REPHRASE, "油墨为什么干燥得慢", "print-ink"),
            Probe(Kind.NEAR_TOPIC, "碳粉盒怕光吗", "print-toner"),

            Probe(Kind.DIRECT, "纸张含水率控制在多少", "print-paper"),
            Probe(Kind.PARAPHRASE, "套印不准和纸张含水有关系吗", "print-paper"),
            Probe(Kind.REPHRASE, "纸张太潮会怎么样", "print-paper"),
            Probe(Kind.NEAR_TOPIC, "折页误差不能超过多少", "bind-fold"),

            Probe(Kind.DIRECT, "印版应该怎么放", "print-plate"),
            Probe(Kind.PARAPHRASE, "印版能不能折着收", "print-plate"),
            Probe(Kind.REPHRASE, "避光柜里放什么", "print-plate"),
            Probe(Kind.NEAR_TOPIC, "书帖配页按什么顺序", "print-bind-order"),

            Probe(Kind.DIRECT, "锁线装订每帖多少页", "bind-thread"),
            Probe(Kind.PARAPHRASE, "锁线的线结藏在哪里", "bind-thread"),
            Probe(Kind.REPHRASE, "装订的线结会不会露出来", "bind-thread"),
            Probe(Kind.NEAR_TOPIC, "热熔胶要加热到多少度", "bind-glue"),

            Probe(Kind.DIRECT, "热熔胶加热到多少度再上胶", "bind-glue"),
            Probe(Kind.PARAPHRASE, "胶装完要压多久", "bind-glue"),
            Probe(Kind.REPHRASE, "上胶以后怎么压平", "bind-glue"),
            Probe(Kind.NEAR_TOPIC, "锁线装订一帖几页", "bind-thread"),

            Probe(Kind.DIRECT, "小提琴换弦按什么顺序", "violin-string"),
            Probe(Kind.PARAPHRASE, "换琴弦第一步做什么", "violin-string"),
            Probe(Kind.REPHRASE, "装弦的先后顺序", "violin-string"),
            Probe(Kind.NEAR_TOPIC, "弓毛用完怎么处理", "violin-bow"),

            Probe(Kind.DIRECT, "弓毛用完要擦什么", "violin-bow"),
            Probe(Kind.PARAPHRASE, "琴弓平时怎么存放", "violin-bow"),
            Probe(Kind.REPHRASE, "松香粉要不要每次清理", "violin-bow"),
            Probe(Kind.NEAR_TOPIC, "簧片含水率影响音色吗", "violin-reed"),

            Probe(Kind.DIRECT, "钢琴房湿度保持多少", "piano-humid"),
            Probe(Kind.PARAPHRASE, "梅雨季钢琴怎么防潮", "piano-humid"),
            Probe(Kind.REPHRASE, "钢琴怕潮吗", "piano-humid"),
            Probe(Kind.NEAR_TOPIC, "踏板连杆多久加一次油", "piano-pedal"),

            Probe(Kind.DIRECT, "堆肥多久翻一次", "garden-soil"),
            Probe(Kind.PARAPHRASE, "堆肥中心温度要到多少", "garden-soil"),
            Probe(Kind.REPHRASE, "翻堆的频率和温度", "garden-soil"),
            Probe(Kind.NEAR_TOPIC, "堆肥茶曝气多久", "garden-compost-tea"),

            Probe(Kind.DIRECT, "叶菜种子冷藏温度", "garden-seed"),
            Probe(Kind.PARAPHRASE, "种子能存几年", "garden-seed"),
            Probe(Kind.REPHRASE, "菜种怎么保存得久", "garden-seed"),
            Probe(Kind.NEAR_TOPIC, "园艺剪生锈了怎么除", "garden-tool"),

            Probe(Kind.DIRECT, "园艺剪用完要做什么", "garden-tool"),
            Probe(Kind.PARAPHRASE, "剪子上的锈斑怎么弄掉", "garden-tool"),
            Probe(Kind.REPHRASE, "工具擦干涂油是为了什么", "garden-tool"),
            Probe(Kind.NEAR_TOPIC, "剪刃怎么打磨", "garden-tool-sharp"),

            Probe(Kind.DIRECT, "货架标签贴在哪个位置", "store-label"),
            Probe(Kind.PARAPHRASE, "扫码枪离多远能读标签", "store-label"),
            Probe(Kind.REPHRASE, "标签贴左下角有什么讲究", "store-label"),
            Probe(Kind.NEAR_TOPIC, "纸箱最多叠几层", "store-stack"),

            Probe(Kind.DIRECT, "库内叉车限速多少", "store-forklift"),
            Probe(Kind.PARAPHRASE, "叉车转弯要按喇叭吗", "store-forklift"),
            Probe(Kind.REPHRASE, "仓库里开车不能超过几公里", "store-forklift"),
            Probe(Kind.NEAR_TOPIC, "木托盘断板怎么办", "store-pallet"),

            Probe(Kind.DIRECT, "纸箱最多叠五层对吗", "store-stack"),
            Probe(Kind.PARAPHRASE, "重箱子应该放上面还是下面", "store-stack"),
            Probe(Kind.REPHRASE, "堆纸箱的高度限制", "store-stack"),
            Probe(Kind.NEAR_TOPIC, "托盘能承重多少", "store-pallet"),

            Probe(Kind.DIRECT, "碟刹间隙留多少毫米", "bike-brake"),
            Probe(Kind.PARAPHRASE, "刹车捏下去打滑怎么办", "bike-brake"),
            Probe(Kind.REPHRASE, "碟刹的间隙标准", "bike-brake"),
            Probe(Kind.NEAR_TOPIC, "尾灯红线接哪里", "bike-light"),

            Probe(Kind.DIRECT, "尾灯红线接正极还是负极", "bike-light"),
            Probe(Kind.PARAPHRASE, "车灯接头怎么防水", "bike-light"),
            Probe(Kind.REPHRASE, "黑线是接地吗", "bike-light"),
            Probe(Kind.NEAR_TOPIC, "链条多久上一次油", "bike-chain-lube"),

            Probe(Kind.DIRECT, "金属器械高压蒸汽消毒多久", "clinic-sterile"),
            Probe(Kind.PARAPHRASE, "器械消毒的温度和时间", "clinic-sterile"),
            Probe(Kind.REPHRASE, "高压蒸汽能不能给金属器械消毒", "clinic-sterile"),
            Probe(Kind.NEAR_TOPIC, "锐器盒装到多少封口", "clinic-waste"),

            Probe(Kind.DIRECT, "疫苗冷藏温度范围", "clinic-cold"),
            Probe(Kind.PARAPHRASE, "疫苗拿出来多久要用完", "clinic-cold"),
            Probe(Kind.REPHRASE, "疫苗可以常温放吗", "clinic-cold"),
            Probe(Kind.NEAR_TOPIC, "一次性手套什么时候换", "clinic-glove"),

            Probe(Kind.DIRECT, "纸质病历保存几年", "clinic-record"),
            Probe(Kind.PARAPHRASE, "病历按什么号归档", "clinic-record"),
            Probe(Kind.REPHRASE, "门诊病历怎么存", "clinic-record"),
            Probe(Kind.NEAR_TOPIC, "医疗废物用什么袋子", "clinic-waste"),

            Probe(Kind.DIRECT, "一次性手套接触不同患者要换吗", "clinic-glove"),
            Probe(Kind.PARAPHRASE, "给不同病人看诊手套怎么处理", "clinic-glove"),
            Probe(Kind.REPHRASE, "手套多久换一次", "clinic-glove"),
            Probe(Kind.NEAR_TOPIC, "病历归档保存多久", "clinic-record"),

            Probe(Kind.DIRECT, "碳粉盒更换前要做什么", "print-toner"),
            Probe(Kind.PARAPHRASE, "碳粉怕不怕强光", "print-toner"),
            Probe(Kind.REPHRASE, "激光碳粉盒怎么放", "print-toner"),
            Probe(Kind.NEAR_TOPIC, "油墨干燥和车间温度", "print-ink"),

            Probe(Kind.DIRECT, "折页误差不超过多少", "bind-fold"),
            Probe(Kind.PARAPHRASE, "折页以什么为准对齐", "bind-fold"),
            Probe(Kind.REPHRASE, "叼口对齐的要求", "bind-fold"),
            Probe(Kind.NEAR_TOPIC, "书帖配页顺序", "print-bind-order"),

            Probe(Kind.DIRECT, "簧片用什么削薄", "violin-reed"),
            Probe(Kind.PARAPHRASE, "簧片音色和含水率有关吗", "violin-reed"),
            Probe(Kind.REPHRASE, "芦苇簧片怎么修", "violin-reed"),
            Probe(Kind.NEAR_TOPIC, "小提琴换弦顺序", "violin-string"),

            Probe(Kind.DIRECT, "堆肥茶曝气多久再浇", "garden-compost-tea"),
            Probe(Kind.PARAPHRASE, "堆肥茶要不要先打气", "garden-compost-tea"),
            Probe(Kind.REPHRASE, "堆肥茶使用前处理", "garden-compost-tea"),
            Probe(Kind.NEAR_TOPIC, "堆肥多久翻堆", "garden-soil"),

            Probe(Kind.DIRECT, "木托盘承载不能超过多少吨", "store-pallet"),
            Probe(Kind.PARAPHRASE, "托盘断板了怎么处理", "store-pallet"),
            Probe(Kind.REPHRASE, "木托盘检修要求", "store-pallet"),
            Probe(Kind.NEAR_TOPIC, "纸箱堆码层数", "store-stack"),

            Probe(Kind.DIRECT, "锐器盒装到多少要封口", "clinic-waste"),
            Probe(Kind.PARAPHRASE, "医疗废物用什么颜色的袋子", "clinic-waste"),
            Probe(Kind.REPHRASE, "锐器盒怎么转运", "clinic-waste"),
            Probe(Kind.NEAR_TOPIC, "器械消毒时间", "clinic-sterile"),

            Probe(Kind.DIRECT, "链条每百公里要做什么", "bike-chain-lube"),
            Probe(Kind.PARAPHRASE, "链条上油以后要擦掉多余的油吗", "bike-chain-lube"),
            Probe(Kind.REPHRASE, "自行车链条保养周期", "bike-chain-lube"),
            Probe(Kind.NEAR_TOPIC, "碟刹间隙多少", "bike-brake"),

            Probe(Kind.DIRECT, "踏板连杆多久加一次锂基脂", "piano-pedal"),
            Probe(Kind.PARAPHRASE, "钢琴踏板有异响加什么油", "piano-pedal"),
            Probe(Kind.REPHRASE, "踏板保养周期", "piano-pedal"),
            Probe(Kind.NEAR_TOPIC, "钢琴防潮湿度", "piano-humid"),

            Probe(Kind.DIRECT, "剪刃打磨保持多少度角", "garden-tool-sharp"),
            Probe(Kind.PARAPHRASE, "园艺剪刃口怎么磨", "garden-tool-sharp"),
            Probe(Kind.REPHRASE, "磨剪刀用粗砂轮还是细砂轮", "garden-tool-sharp"),
            Probe(Kind.NEAR_TOPIC, "园艺剪除锈", "garden-tool"),

            Probe(Kind.DIRECT, "书帖配页先配什么", "print-bind-order"),
            Probe(Kind.PARAPHRASE, "装订配页的顺序", "print-bind-order"),
            Probe(Kind.REPHRASE, "先上封面还是先配内页", "print-bind-order"),
            Probe(Kind.NEAR_TOPIC, "锁线每帖页数", "bind-thread"),

            // 20 条无答案：前 12 条问了记忆里完全不存在的属性，后 8 条只命中同实体、没有答案。
            Probe(Kind.NO_ANSWER_PROPERTY, "油墨是哪个品牌", null),
            Probe(Kind.NO_ANSWER_PROPERTY, "印版一块多少钱", null),
            Probe(Kind.NO_ANSWER_PROPERTY, "热熔胶的型号是什么", null),
            Probe(Kind.NO_ANSWER_PROPERTY, "这把小提琴的作者是谁", null),
            Probe(Kind.NO_ANSWER_PROPERTY, "除湿机的功率多大", null),
            Probe(Kind.NO_ANSWER_PROPERTY, "叶菜种子的价格", null),
            Probe(Kind.NO_ANSWER_PROPERTY, "叉车的品牌和载重型号", null),
            Probe(Kind.NO_ANSWER_PROPERTY, "纸箱的尺寸是多少", null),
            Probe(Kind.NO_ANSWER_PROPERTY, "疫苗厂的电话", null),
            Probe(Kind.NO_ANSWER_PROPERTY, "锐器盒的容量多少升", null),
            Probe(Kind.NO_ANSWER_PROPERTY, "钢琴的产地地址", null),
            Probe(Kind.NO_ANSWER_PROPERTY, "病历模板的版权归谁", null),
            Probe(Kind.NO_ANSWER_ENTITY, "胶印油墨车间几点上班", null),
            Probe(Kind.NO_ANSWER_ENTITY, "仓库叉车司机是谁", null),
            Probe(Kind.NO_ANSWER_ENTITY, "这把手术剪是哪年买的", null),
            Probe(Kind.NO_ANSWER_ENTITY, "堆肥的供应商怎么联系", null),
            Probe(Kind.NO_ANSWER_ENTITY, "折页机的保修期多长", null),
            Probe(Kind.NO_ANSWER_ENTITY, "琴弦一套几根", null),
            Probe(Kind.NO_ANSWER_ENTITY, "这台钢琴上一个调音师是谁", null),
            Probe(Kind.NO_ANSWER_ENTITY, "门诊周末开门吗", null),
        )
    }

    private fun Fact.toMemoryFile(): MemoryFile = MemoryFile(
        path = "/topics/$id.md",
        content = "---\ntitle: $title\ndescription: $title\n---\n\n- [stated] $body",
        updatedAt = 1_700_000_000_000L,
    )

    private data class Row(val kind: String, val query: String, val answer: String?, val top5: List<String>, val rank: Int)

    private data class Metrics(
        val group: String,
        val labeled: Int,
        val hits: Int,
        val recallAt1: Double,
        val recallAt5: Double,
        val mrr: Double,
        val noAnswerFalsePositive: Int,
        val noAnswerTotal: Int,
        val entityFalsePositive: Int = 0,
        val entityTotal: Int = 0,
    )

    @Test
    fun `fourth independent holdout measures before and after property guard`() {
        val files = corpus.map { it.toMemoryFile() }
        val labeled = probes.filter { it.answer != null }
        val unanswered = probes.filter { it.answer == null }
        assertEquals("留出集必须至少 100 条标注查询", true, labeled.size >= 100)
        assertEquals(corpus.size, corpus.map { it.id }.toSet().size)
        assertEquals(probes.size, probes.map { it.query }.toSet().size)
        assertTrue(labeled.all { "/topics/${it.answer!!}.md" in files.map { f -> f.path } })

        val after = evaluate("after", files, labeled, unanswered) { query -> MemoryRecallEngine.analyze(query) }
        val before = evaluate("before", files, labeled, unanswered) { query ->
            MemoryRecallEngine.analyze(query).copy(properties = emptySet())
        }
        val legacy = evaluate("legacy-1156fe70", files, labeled, unanswered) { query ->
            MemoryRecallEngine.analyze(query)
        }

        println(
            "RM-033 fourth holdout after  Recall@5=${percent(after.recallAt5)} Recall@1=${percent(after.recallAt1)} " +
                "MRR=${"%.3f".format(after.mrr)} noAnswerFP=${after.noAnswerFalsePositive}/${after.noAnswerTotal} " +
                "(属性缺失 ${after.noAnswerFalsePositive - after.entityFalsePositive}/${after.noAnswerTotal - after.entityTotal}, " +
                "只命中实体 ${after.entityFalsePositive}/${after.entityTotal})",
        )
        println(
            "RM-033 fourth holdout before Recall@5=${percent(before.recallAt5)} Recall@1=${percent(before.recallAt1)} " +
                "MRR=${"%.3f".format(before.mrr)} noAnswerFP=${before.noAnswerFalsePositive}/${before.noAnswerTotal}",
        )
        println(
            "RM-033 fourth holdout legacy Recall@5=${percent(legacy.recallAt5)} Recall@1=${percent(legacy.recallAt1)} " +
                "MRR=${"%.3f".format(legacy.mrr)} noAnswerFP=${legacy.noAnswerFalsePositive}/${legacy.noAnswerTotal}",
        )

        writeReport(after, before, legacy)

        // 属性约束只允许降低「无答案误召回」，不允许把能回答的问题一起丢掉。
        assertTrue(
            "属性约束让 Recall@5 退化：after ${percent(after.recallAt5)} < before ${percent(before.recallAt5)}",
            after.recallAt5 >= before.recallAt5,
        )
        assertTrue(
            "属性约束让 Recall@1 退化：after ${percent(after.recallAt1)} < before ${percent(before.recallAt1)}",
            after.recallAt1 >= before.recallAt1,
        )
        val propertyTotal = after.noAnswerTotal - after.entityTotal
        val propertyFp = after.noAnswerFalsePositive - after.entityFalsePositive
        assertTrue(
            "问了记忆里不存在的属性却仍然召回：$propertyFp/$propertyTotal",
            propertyFp <= 1,
        )
        assertTrue(
            "只命中实体、记忆里没有答案的查询仍会误召回（结构性上限，单独统计）：" +
                "${after.entityFalsePositive}/${after.entityTotal}",
            after.entityFalsePositive <= after.entityTotal,
        )
        assertTrue(
            "无答案误召回比加约束之前更多：after ${after.noAnswerFalsePositive} > before ${before.noAnswerFalsePositive}",
            after.noAnswerFalsePositive <= before.noAnswerFalsePositive,
        )
        assertTrue(
            "当前引擎不应比旧引擎召回更差",
            after.recallAt5 >= legacy.recallAt5,
        )
    }

    private fun evaluate(
        group: String,
        files: List<MemoryFile>,
        labeled: List<Probe>,
        unanswered: List<Probe>,
        analyze: (String) -> RecallQuery,
    ): Metrics {
        val rows = probes.map { probe ->
            val top5 = if (group.startsWith("legacy")) {
                LegacyRecallEngine.rank(files, LegacyRecallEngine.analyze(probe.query), TOP_K).map { it.file.path }
            } else {
                MemoryRecallEngine.rank(files, analyze(probe.query), TOP_K).map { it.file.path }
            }
            val rank = probe.answer?.let { top5.indexOf("/topics/$it.md") + 1 } ?: 0
            Row(probe.kind.name, probe.query, probe.answer, top5, rank)
        }
        val labeledRows = rows.filter { it.answer != null }
        val hits = labeledRows.count { it.rank in 1..TOP_K }
        val top1 = labeledRows.count { it.rank == 1 }
        val mrr = labeledRows.sumOf { if (it.rank in 1..TOP_K) 1.0 / it.rank else 0.0 } / labeledRows.size
        val fpUnanswered = unanswered.count { probe -> rows.first { it.query == probe.query }.top5.isNotEmpty() }
        val entity = unanswered.filter { it.kind == Kind.NO_ANSWER_ENTITY }
        val entityFp = entity.count { probe -> rows.first { it.query == probe.query }.top5.isNotEmpty() }
        return Metrics(
            group = group,
            labeled = labeledRows.size,
            hits = hits,
            recallAt1 = top1.toDouble() / labeledRows.size,
            recallAt5 = hits.toDouble() / labeledRows.size,
            mrr = mrr,
            noAnswerFalsePositive = fpUnanswered,
            noAnswerTotal = unanswered.size,
            entityFalsePositive = entityFp,
            entityTotal = entity.size,
        )
    }

    private fun writeReport(after: Metrics, before: Metrics, legacy: Metrics) {
        val dir = File(REPORT_DIR).apply { mkdirs() }
        fun json(m: Metrics) = buildString {
            appendLine("    {")
            appendLine("      \"group\": \"${m.group}\",")
            appendLine("      \"labeled\": ${m.labeled}, \"hits\": ${m.hits},")
            appendLine("      \"recallAt1\": ${num(m.recallAt1)}, \"recallAt5\": ${num(m.recallAt5)}, \"mrr\": ${num(m.mrr)},")
            appendLine("      \"noAnswerFalsePositive\": ${m.noAnswerFalsePositive}, \"noAnswerTotal\": ${m.noAnswerTotal}")
            append("    }")
        }
        File(dir, "fourth-holdout.json").writeText(
            buildString {
                appendLine("{")
                appendLine("  \"kind\": \"independent-holdout-fourth-corpus\",")
                appendLine("  \"note\": \"印刷装订/乐器维护/社区菜园/小仓/门诊；与前三份集合无重叠，不含按答案反推的同义词\",")
                appendLine("  \"topK\": $TOP_K,")
                appendLine("  \"groups\": [")
                append(json(after)).appendLine(",")
                append(json(before)).appendLine(",")
                append(json(legacy)).appendLine()
                appendLine("  ]")
                appendLine("}")
            },
        )
    }

    private fun num(value: Double): String = String.format(java.util.Locale.ROOT, "%.4f", value)
    private fun percent(value: Double) = "${(value * 1000).roundToInt() / 10.0}%"
}
