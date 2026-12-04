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

/**
 * RM-033 第五份标注集：全新盲测（装修 / 家电 / 汽车 / 就医 / 宠物 / 签证 / 理财 / 烘焙 / 数码 / 社区）。
 *
 * 与仓库已有四份语料**零重叠**，且与它们的主题域完全分开：
 * - `MemoryRecallEvalTest`：应用开发（Kotlin / Room / 发版）；
 * - `IndependentMemoryRecallHoldoutTest`：场馆 / 渡船 / 苗圃；
 * - `MemoryRecallHybridHoldoutTest`：露营 / 厨房 / 家居养护；
 * - `Rm033IndependentEvalTest`：个人日常 / 工作行政 / 出行 / 健康饮食。
 *
 * 标注纪律：本文件的 44 条事实、100 条查询在写进仓库前一次性写定，之后**不改问法**。
 * [frozenCorpusDigest] 把当时的事实与标注算成一个 SHA-256 常量，任何人改动语料都会让测试先红，
 * 而不是悄悄把分数调上去。改语料必须显式换 digest 并在提交说明里写清原因。
 *
 * 诚实口径：这是「开发者自己写的独立集」，不是真实用户分布；它只证明引擎在这批新主题上
 * 不是靠背题库过关。没有真实 embedding 服务前，跨比喻、跨语言的说法仍然召回不到。
 */
class Rm033BlindHoldoutTest {

    private companion object {
        const val TOP_K = 5
        const val SCOPE = "rm033-blind"
        const val REPORT_DIR = "build/reports/memory-recall"
        /** 语料冻结指纹：事实 + 标注问法，按固定顺序拼接后的 SHA-256。 */
        const val FROZEN_DIGEST = "9e3b8425858e706e20ce38685ec66438a0ab2a734bd74fc664ffe10faae51f31"
    }

    private data class Fact(val id: String, val title: String, val body: String)
    private data class Probe(val tag: String, val query: String, val answer: String?)

    private val facts: List<Fact> = listOf(
        Fact("ac-filter", "空调滤网清洗", "空调滤网两个月拆下来洗一次，室外机每年请师傅上门清洗"),
        Fact("washer-drain", "洗衣机排水慢", "洗衣机排水慢多半是排水滤网被绒毛堵住，拆开清理就好"),
        Fact("fridge-frost", "冰箱结霜", "冷藏室结霜是门封条不严，化霜以后要换一条新封条"),
        Fact("router-signal", "次卧信号差", "次卧信号差，把路由器从弱电箱挪到客厅电视柜上方"),
        Fact("water-filter", "净水器滤芯", "净水器滤芯半年换一次，换芯之前先关进水三通"),
        Fact("gas-stove", "燃气灶打不着", "燃气灶打不着火先换电池，点火针积碳用砂纸擦干净"),
        Fact("toilet-tank", "马桶水箱漏水", "马桶水箱一直进水是浮球卡住，调一下水位阀就好"),
        Fact("curtain-width", "窗帘尺寸", "窗帘按窗宽的一点八倍买，落地款离地两厘米"),
        Fact("tile-grout", "瓷砖美缝", "瓷砖美缝要等水泥完全干透，至少七天以后再施工"),
        Fact("paint-wall", "刷墙流程", "刷墙先铲掉起皮的旧腻子，乳胶漆刷两遍，中间打磨一遍"),
        Fact("tile-hollow", "瓷砖空鼓", "瓷砖空鼓用空鼓锤敲，边角空鼓可以灌浆补"),
        Fact("formaldehyde", "甲醛检测", "装修完通风三个月，甲醛检测找有 CMA 认证的机构"),
        Fact("car-oil", "机油更换", "全合成机油一万公里换一次，机滤跟着一起换"),
        Fact("tire-pressure", "胎压标准", "胎压按车门框标签打到二点四，冬天可以高零点一"),
        Fact("brake-pad", "刹车片厚度", "刹车片低于三毫米必须换，刹车有异响先检查这个"),
        Fact("car-insurance", "车险配置", "车险三者险买到两百万，交强险到期前一个月续"),
        Fact("battery-jump", "电瓶搭电", "电瓶亏电搭电先接正极再接负极，着车后先拆负极"),
        Fact("hospital-reg", "医院挂号", "去医院先在公众号挂当天的号，专家号要提前一周抢"),
        Fact("med-allergy", "用药过敏史", "吃头孢之前要确认没有青霉素过敏史"),
        Fact("blood-test", "抽血空腹", "抽血前一晚十点以后不吃东西，早上空腹去抽"),
        Fact("thyroid-nodule", "甲状腺结节复查", "体检报告里甲状腺结节三类，半年复查一次 B 超"),
        Fact("dental-clean", "洗牙频率", "洗牙半年一次，牙结石多了会牙龈出血"),
        Fact("dog-vaccine", "狗疫苗", "狗每年打一次狂犬疫苗和八联，疫苗本要留着"),
        Fact("dog-walk", "遛狗时间", "狗每天早晚各遛一次，在小区里必须牵绳"),
        Fact("fish-tank", "鱼缸换水", "鱼缸一周换三分之一的水，换之前先把水困好除氯"),
        Fact("visa-photo", "签证照片要求", "签证照片要白底两寸，不能戴眼镜"),
        Fact("visa-flow", "签证银行流水", "办签证打印近半年银行流水，余额最好五万以上"),
        Fact("flight-baggage", "国际航班行李额", "国际航班经济舱托运一件二十三公斤，超重按票价百分之一点五收费"),
        Fact("hotel-checkin", "酒店入住时间", "酒店下午两点才能入住，早到可以先寄存行李"),
        Fact("travel-insurance", "旅行保险", "出境买旅行保险重点看医疗保额和紧急救援"),
        Fact("budget-split", "工资分配", "每月工资按五三二分配，一半生活三成储蓄两成弹性"),
        Fact("fund-plan", "基金定投", "基金定投每周四扣款，跌的时候也不要停扣"),
        Fact("credit-card", "信用卡还款日", "信用卡账单日五号，还款日二十五号，自动还款绑工资卡"),
        Fact("time-deposit", "定期存款", "定期存款分成三笔存，一年期滚着存"),
        Fact("cookie-bake", "烤饼干", "烤饼干黄油软化到手指能按出坑，烤箱提前预热一百八十度"),
        Fact("bread-proof", "面包发酵", "面包第一次发酵到两倍大，手指戳洞不回缩"),
        Fact("chiffon-cake", "戚风蛋糕", "戚风蛋糕一百五十度烤五十分钟，出炉立刻倒扣"),
        Fact("phone-battery", "手机电池健康", "手机电池健康低于八十再换，别边充边玩"),
        Fact("laptop-fan", "笔记本风扇响", "笔记本风扇响是灰多，拆后盖清灰换硅脂"),
        Fact("photo-backup", "照片备份", "照片存两份，一份移动硬盘一份网盘"),
        Fact("earbuds-reset", "耳机重置", "无线耳机左耳连不上，放回充电仓长按十五秒重置"),
        Fact("package-locker", "快递柜取件", "快递默认放小区快递柜，超时要去物业拿"),
        Fact("neighbor-noise", "楼上噪音", "楼上晚上十点以后拖椅子，先找物业协调"),
        Fact("parking-space", "车位租用", "小区地下车位月租三百，找物业登记车牌"),
    )

    private val probes: List<Probe> = listOf(
        Probe("PARAPHRASE", "空调滤网多久洗一回", "ac-filter"),
        Probe("COLLOQUIAL", "外机要不要请人洗", "ac-filter"),
        Probe("PARAPHRASE", "洗衣机排水不利索是什么原因", "washer-drain"),
        Probe("COLLOQUIAL", "洗衣机能排水但特别慢", "washer-drain"),
        Probe("PARAPHRASE", "冷藏室老结冰怎么办", "fridge-frost"),
        Probe("COLLOQUIAL", "冰箱门关不严会结霜吗", "fridge-frost"),
        Probe("DISTRACTOR", "卧室上网老是卡", "router-signal"),
        Probe("PARAPHRASE", "路由器放哪里信号好一点", "router-signal"),
        Probe("PARAPHRASE", "净水器多久更换一次滤芯", "water-filter"),
        Probe("COLLOQUIAL", "换滤芯前要关哪个阀门", "water-filter"),
        Probe("PARAPHRASE", "灶台点不着火先查什么", "gas-stove"),
        Probe("COLLOQUIAL", "燃气灶电池多久换", "gas-stove"),
        Probe("PARAPHRASE", "马桶一直上水停不下来", "toilet-tank"),
        Probe("COLLOQUIAL", "水箱里的浮球卡住了", "toilet-tank"),
        Probe("PARAPHRASE", "窗帘买多宽的合适", "curtain-width"),
        Probe("COLLOQUIAL", "落地窗帘离地留多少", "curtain-width"),
        Probe("PARAPHRASE", "美缝什么时候可以做", "tile-grout"),
        Probe("COLLOQUIAL", "瓷砖缝等几天再填", "tile-grout"),
        Probe("PARAPHRASE", "旧墙翻新怎么处理基层", "paint-wall"),
        Probe("COLLOQUIAL", "乳胶漆要刷几遍", "paint-wall"),
        Probe("PARAPHRASE", "怎么判断地砖有没有空鼓", "tile-hollow"),
        Probe("COLLOQUIAL", "边角的砖空了自己能补吗", "tile-hollow"),
        Probe("PARAPHRASE", "新房甲醛怎么测才准", "formaldehyde"),
        Probe("COLLOQUIAL", "装修完通风多久能住", "formaldehyde"),
        Probe("PARAPHRASE", "全合成机油多久换", "car-oil"),
        Probe("COLLOQUIAL", "换机油要不要连机滤一起", "car-oil"),
        Probe("PARAPHRASE", "轮胎气压打多少合适", "tire-pressure"),
        Probe("COLLOQUIAL", "冬天胎压要不要高一点", "tire-pressure"),
        Probe("PARAPHRASE", "刹车片磨到多薄要换", "brake-pad"),
        Probe("DISTRACTOR", "踩刹车有响声是怎么回事", "brake-pad"),
        Probe("PARAPHRASE", "三者险买多少额度够", "car-insurance"),
        Probe("COLLOQUIAL", "交强险什么时候续", "car-insurance"),
        Probe("PARAPHRASE", "车子电瓶没电怎么搭线", "battery-jump"),
        Probe("COLLOQUIAL", "搭电先接哪一头", "battery-jump"),
        Probe("PARAPHRASE", "去医院怎么挂专家号", "hospital-reg"),
        Probe("COLLOQUIAL", "当天去还能挂上号吗", "hospital-reg"),
        Probe("PARAPHRASE", "吃头孢要注意什么", "med-allergy"),
        Probe("DISTRACTOR", "青霉素过敏能不能吃消炎药", "med-allergy"),
        Probe("PARAPHRASE", "抽血前能不能吃早饭", "blood-test"),
        Probe("COLLOQUIAL", "明天早上抽血今晚几点断食", "blood-test"),
        Probe("PARAPHRASE", "甲状腺结节多久查一次", "thyroid-nodule"),
        Probe("COLLOQUIAL", "体检说有结节三类要紧吗", "thyroid-nodule"),
        Probe("PARAPHRASE", "洗牙间隔多久比较好", "dental-clean"),
        Probe("COLLOQUIAL", "牙龈出血是不是牙结石", "dental-clean"),
        Probe("PARAPHRASE", "狗每年要打哪些针", "dog-vaccine"),
        Probe("COLLOQUIAL", "疫苗本还要留着吗", "dog-vaccine"),
        Probe("PARAPHRASE", "一天遛几次狗合适", "dog-walk"),
        Probe("COLLOQUIAL", "小区里遛狗要牵绳吗", "dog-walk"),
        Probe("PARAPHRASE", "鱼缸多久换一次水", "fish-tank"),
        Probe("COLLOQUIAL", "换水之前要不要晒水", "fish-tank"),
        Probe("PARAPHRASE", "签证用的照片有什么要求", "visa-photo"),
        Probe("COLLOQUIAL", "办签证照片能戴眼镜吗", "visa-photo"),
        Probe("PARAPHRASE", "签证要准备多少银行流水", "visa-flow"),
        Probe("COLLOQUIAL", "流水余额不够五万怎么办", "visa-flow"),
        Probe("PARAPHRASE", "国际航班能托运多少行李", "flight-baggage"),
        Probe("COLLOQUIAL", "行李超重怎么收费", "flight-baggage"),
        Probe("PARAPHRASE", "酒店几点可以办入住", "hotel-checkin"),
        Probe("COLLOQUIAL", "到早了行李能先放前台吗", "hotel-checkin"),
        Probe("PARAPHRASE", "出境旅行险看哪些条款", "travel-insurance"),
        Probe("DISTRACTOR", "国外生病了保险能报吗", "travel-insurance"),
        Probe("PARAPHRASE", "每个月工资怎么分配", "budget-split"),
        Probe("COLLOQUIAL", "五三二是什么意思", "budget-split"),
        Probe("PARAPHRASE", "定投扣款日是哪天", "fund-plan"),
        Probe("COLLOQUIAL", "基金跌了还要继续投吗", "fund-plan"),
        Probe("PARAPHRASE", "信用卡几号还款", "credit-card"),
        Probe("COLLOQUIAL", "自动还款绑的哪张卡", "credit-card"),
        Probe("PARAPHRASE", "定期存款怎么存划算", "time-deposit"),
        Probe("COLLOQUIAL", "存款分几笔存比较好", "time-deposit"),
        Probe("PARAPHRASE", "烤饼干黄油要软化到什么程度", "cookie-bake"),
        Probe("COLLOQUIAL", "烤箱要提前预热吗", "cookie-bake"),
        Probe("PARAPHRASE", "面包发到什么程度算好", "bread-proof"),
        Probe("COLLOQUIAL", "面团戳洞不回缩就可以了吗", "bread-proof"),
        Probe("PARAPHRASE", "戚风蛋糕烤多久", "chiffon-cake"),
        Probe("COLLOQUIAL", "蛋糕出炉为什么要倒扣", "chiffon-cake"),
        Probe("PARAPHRASE", "手机电池健康到多少该换", "phone-battery"),
        Probe("COLLOQUIAL", "边充电边玩手机伤电池吗", "phone-battery"),
        Probe("PARAPHRASE", "笔记本风扇一直响怎么办", "laptop-fan"),
        Probe("COLLOQUIAL", "清灰要换硅脂吗", "laptop-fan"),
        Probe("PARAPHRASE", "照片怎么备份比较稳妥", "photo-backup"),
        Probe("COLLOQUIAL", "照片只存网盘够不够", "photo-backup"),
        Probe("PARAPHRASE", "耳机一只连不上怎么恢复", "earbuds-reset"),
        Probe("COLLOQUIAL", "耳机放回仓里长按有用吗", "earbuds-reset"),
        Probe("PARAPHRASE", "快递放柜子里超时了去哪拿", "package-locker"),
        Probe("COLLOQUIAL", "快递柜取件码过期怎么办", "package-locker"),
        Probe("PARAPHRASE", "楼上半夜挪家具找谁", "neighbor-noise"),
        Probe("COLLOQUIAL", "邻居太吵可以先找物业吗", "neighbor-noise"),
        Probe("PARAPHRASE", "地下车位一个月多少钱", "parking-space"),
        Probe("COLLOQUIAL", "租车位要去哪里登记", "parking-space"),
        Probe("CROSS_SESSION", "上次说的那个车险额度是多少来着", "car-insurance"),
        Probe("CROSS_SESSION", "之前聊过冰箱结冰的事，结论是什么", "fridge-frost"),
        Probe("CROSS_SESSION", "我记得提过洗牙，多久一次", "dental-clean"),
        Probe("CROSS_SESSION", "前面说过签证流水，要多少余额", "visa-flow"),
        Probe("CROSS_SESSION", "之前问过胎压，标准是多少", "tire-pressure"),
        Probe("CROSS_SESSION", "上次说照片备份，存几份", "photo-backup"),
        Probe("DISTRACTOR", "空调外机声音大是不是要加氟", "ac-filter"),
        Probe("DISTRACTOR", "洗衣机甩干时晃得厉害", "washer-drain"),
        Probe("DISTRACTOR", "冰箱冷藏室不制冷", "fridge-frost"),
        Probe("DISTRACTOR", "燃气灶火苗发黄", "gas-stove"),
        Probe("DISTRACTOR", "马桶盖松了怎么拧紧", "toilet-tank"),
        Probe("DISTRACTOR", "墙面有裂缝要不要铲", "paint-wall"),
        Probe("DISTRACTOR", "汽车空调不凉", "car-oil"),
        Probe("DISTRACTOR", "医院停车方便吗", "hospital-reg"),
        Probe("DISTRACTOR", "狗粮买什么牌子", "dog-vaccine"),
        Probe("DISTRACTOR", "酒店含早餐吗", "hotel-checkin"),
        // 无答案：问的是库里根本没记过的事，正确行为是返回空
        Probe("NO_ANSWER", "护照什么时候到期", null),
        Probe("NO_ANSWER", "公司年假有几天", null),
        Probe("NO_ANSWER", "车险是哪家公司的", null),
        Probe("NO_ANSWER", "房贷利率是多少", null),
        Probe("NO_ANSWER", "公积金能贷多少钱", null),
        Probe("NO_ANSWER", "上次体检一共花了多少钱", null),
        Probe("NO_ANSWER", "路由器是什么牌子的", null),
        Probe("NO_ANSWER", "猫叫什么名字", null),
        Probe("NO_ANSWER", "装修总共花了多少", null),
        Probe("NO_ANSWER", "签证一般多久能下来", null),
        Probe("NO_ANSWER", "冰箱是哪一年买的", null),
        Probe("NO_ANSWER", "物业费一个月多少", null),
    )

    @Test
    fun `blind corpus is frozen and meets labeling coverage`() {
        assertEquals(facts.size, facts.map { it.id }.toSet().size)
        assertEquals(probes.size, probes.map { it.query }.toSet().size)
        val ids = facts.map { it.id }.toSet()
        assertTrue(probes.filter { it.answer != null }.all { it.answer in ids })
        assertTrue("标注有答案查询不足 100 条", probes.count { it.answer != null } >= 100)
        assertEquals("无答案查询固定 12 条", 12, probes.count { it.answer == null })

        val digest = corpusDigest()
        if (FROZEN_DIGEST == "PENDING") {
            println("RM-033 BLIND corpus digest=$digest（首次生成，需写回 FROZEN_DIGEST）")
        } else {
            assertEquals("语料被改动过：改标注必须同时更新 FROZEN_DIGEST 并在提交说明里写原因", FROZEN_DIGEST, digest)
        }
    }

    @Test
    fun `blind holdout reports recall and false recall`() = runBlocking {
        val dao = FakeMemoryDAO()
        dao.upsertFiles(facts.map { fact ->
            MemoryFileEntity(
                SCOPE,
                "/blind/${fact.id}.md",
                "---\ntitle: ${fact.title}\n---\n\n- [stated] ${fact.body}",
                1_700_000_000_000L,
            )
        })
        val repository = MemoryRepository(dao)

        val labeled = probes.filter { it.answer != null }
        val unanswered = probes.filter { it.answer == null }
        val rows = probes.map { probe ->
            val result = repository.searchRecallWithDiagnostics(SCOPE, probe.query, limit = TOP_K)
            val top5 = result.files.map { it.path }
            assertTrue(top5.size <= TOP_K)
            Triple(probe, top5, probe.answer?.let { top5.indexOf("/blind/$it.md") + 1 } ?: 0)
        }

        val hits = rows.count { it.third in 1..TOP_K }
        val recallAt5 = hits.toDouble() / labeled.size
        val recallAt1 = rows.count { it.third == 1 }.toDouble() / labeled.size
        val mrr = rows.sumOf { if (it.third in 1..TOP_K) 1.0 / it.third else 0.0 } / labeled.size
        val falsePositives = rows.count { it.first.answer == null && it.second.isNotEmpty() }
        val byTag: Map<String, Int> = labeled.groupBy { it.tag }.mapValues { (tag, group) ->
            val queries = group.map { it.query }.toSet()
            rows.count { it.first.query in queries && it.third in 1..TOP_K }
        }

        println(
            "RM-033 BLIND Recall@5=${pct(recallAt5)} Recall@1=${pct(recallAt1)} MRR=${"%.3f".format(mrr)} " +
                "noAnswerAccuracy=${pct(1.0 - falsePositives.toDouble() / unanswered.size)} " +
                "noAnswerFP=$falsePositives/${unanswered.size} labeled=${labeled.size} facts=${facts.size}",
        )
        byTag.forEach { (tag, hitCount) ->
            val total = labeled.count { it.tag == tag }
            println("RM-033 BLIND $tag Recall@5=${pct(hitCount.toDouble() / total)} ($hitCount/$total)")
        }
        rows.filter { it.first.answer == null && it.second.isNotEmpty() }.forEach { row ->
            println("RM-033 BLIND FALSE_RECALL query=${row.first.query} top5=${
                row.second.joinToString(",") { it.substringAfterLast('/').removeSuffix(".md") }
            }")
        }
        rows.filter { it.first.answer != null && it.third == 0 }.forEach { row ->
            println("RM-033 BLIND MISS query=${row.first.query} answer=${row.first.answer} top5=${
                row.second.joinToString(",") { it.substringAfterLast('/').removeSuffix(".md") }
            }")
        }

        writeReport(recallAt5, recallAt1, mrr, falsePositives, unanswered.size, labeled.size, rows.map {
            mapOf(
                "tag" to it.first.tag,
                "query" to it.first.query,
                "answer" to it.first.answer,
                "rank" to it.third,
                "top5" to it.second,
            )
        })
    }

    private fun writeReport(
        recallAt5: Double,
        recallAt1: Double,
        mrr: Double,
        falsePositives: Int,
        noAnswerTotal: Int,
        labeled: Int,
        rows: List<Map<String, Any?>>,
    ) {
        val dir = File(REPORT_DIR).apply { mkdirs() }
        val json = buildString {
            appendLine("{")
            appendLine("  \"kind\": \"rm033-blind-holdout\",")
            appendLine("  \"digest\": \"${corpusDigest()}\",")
            appendLine("  \"labeled\": $labeled,")
            appendLine("  \"recallAt1\": ${"%.4f".format(recallAt1)},")
            appendLine("  \"recallAt5\": ${"%.4f".format(recallAt5)},")
            appendLine("  \"mrr\": ${"%.4f".format(mrr)},")
            appendLine("  \"noAnswerTotal\": $noAnswerTotal,")
            appendLine("  \"noAnswerFalsePositive\": $falsePositives,")
            appendLine("  \"rows\": [")
            append(rows.joinToString(",\n") { row ->
                val top5 = (row["top5"] as List<*>).joinToString(", ") { "\"$it\"" }
                "    {\"tag\": \"${row["tag"]}\", \"query\": \"${row["query"]}\", " +
                    "\"answer\": ${row["answer"]?.let { "\"$it\"" } ?: "null"}, \"rank\": ${row["rank"]}, \"top5\": [$top5]}"
            })
            appendLine()
            appendLine("  ]")
            appendLine("}")
        }
        File(dir, "rm033-blind.json").writeText(json)
    }

    private fun corpusDigest(): String {
        val payload = buildString {
            for (fact in facts) appendLine("F|${fact.id}|${fact.title}|${fact.body}")
            for (probe in probes) appendLine("P|${probe.tag}|${probe.query}|${probe.answer ?: "-"}")
        }
        val bytes = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun pct(value: Double) = "${(value * 1000).toInt() / 10.0}%"
}
