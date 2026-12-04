package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Both documents and questions are independent of MemoryRecallEvalTest's app-development corpus. */
class IndependentMemoryRecallHoldoutTest {
    private data class Fact(val id: String, val title: String, val body: String)
    private enum class Kind { PARAPHRASE, CLOSE_DISTRACTOR, NO_ANSWER }
    private data class Probe(val kind: Kind, val query: String, val answer: String? = null)

    private val corpus = listOf(
        Fact("north-locker", "陶艺柜钥匙", "北馆的陶艺储物柜钥匙交给值班窑工，周二领取。"),
        Fact("south-locker", "舞台柜钥匙", "南馆的舞台储物柜钥匙由排练领队保管，周五领取。"),
        Fact("east-locker", "棋社柜钥匙", "东馆的棋社储物柜钥匙放在签到桌，周日领取。"),
        Fact("sound-foam", "排练室吸音材料", "鼓房墙面贴回收毛毡，减轻室内回声。"),
        Fact("sound-safety", "排练室安全器材", "鼓房门后有橙色灭火毯，每月检查一次。"),
        Fact("moon-bread", "月形面包面团", "小月牙面包的生面团须在冷藏柜缓慢发酵一夜。"),
        Fact("moon-clay", "月形陶盘胚体", "小月牙陶盘的泥坯放竹架阴干三天，不能晒太阳。"),
        Fact("garden-water", "针叶育苗灌溉", "松苗只在清晨用滴灌浇水，花坛用喷头。"),
        Fact("garden-light", "针叶育苗光照", "松苗幼株放在遮阳网下，不能正午暴晒。"),
        Fact("garden-flower", "花坛补种", "西侧花坛秋天播矢车菊，东侧播金盏花。"),
        Fact("ferry-bike", "河渡载车", "带自行车坐渡船要走货运坡道，前轮先上。"),
        Fact("ferry-dog", "河渡载犬", "带狗坐渡船要在后甲板系短牵引绳。"),
        Fact("archive-paper", "纸地图整理", "纸质航线图展开平放在无酸档案盒里。"),
        Fact("archive-photo", "玻璃底片整理", "玻璃底片竖放进防潮箱，不可堆叠。"),
        Fact("night-telescope", "观星设备", "折射望远镜借用须登记目镜编号，借期两晚。"),
        Fact("night-field", "观鸟设备", "便携双筒镜借用须抵押领队证件，借期半天。"),
        Fact("ledger-tea", "茶摊补货", "茶摊的茉莉茶用蓝盖密封罐补货。"),
        Fact("ledger-soap", "皂摊补货", "手工皂在木箱里按香型分格摆放。"),
    )

    private val probes = listOf(
        Probe(Kind.PARAPHRASE, "哪里收养松树小苗、幼株需要避开直晒吗", "garden-light"),
        Probe(Kind.PARAPHRASE, "木头容器怎么安排各种气味的清洁块", "ledger-soap"),
        Probe(Kind.PARAPHRASE, "鼓房的声音反弹要靠何种材质压下去", "sound-foam"),
        Probe(Kind.PARAPHRASE, "有狗同行过河该把它拴在船的哪边", "ferry-dog"),
        Probe(Kind.PARAPHRASE, "存旧航海纸张是摊开还是立起", "archive-paper"),
        Probe(Kind.PARAPHRASE, "奶油色新月形烘焙坯如何隔夜醒发", "moon-bread"),
        Probe(Kind.CLOSE_DISTRACTOR, "南馆储物柜钥匙找哪位", "south-locker"),
        Probe(Kind.CLOSE_DISTRACTOR, "北馆储物柜钥匙周几领", "north-locker"),
        Probe(Kind.CLOSE_DISTRACTOR, "小月牙陶盘能放太阳下干吗", "moon-clay"),
        Probe(Kind.CLOSE_DISTRACTOR, "带自行车坐渡船走哪个坡道", "ferry-bike"),
        Probe(Kind.CLOSE_DISTRACTOR, "借望远镜观星时登记什么编号", "night-telescope"),
        Probe(Kind.CLOSE_DISTRACTOR, "不是松苗，西侧花坛要播什么", "garden-flower"),
        Probe(Kind.NO_ANSWER, "渡船上的自行车票多少钱"),
        Probe(Kind.NO_ANSWER, "鼓房的灭火毯是哪个品牌"),
        Probe(Kind.NO_ANSWER, "东馆储物柜的备用钥匙放哪"),
        Probe(Kind.NO_ANSWER, "纸质航线图的版权是谁的"),
        Probe(Kind.NO_ANSWER, "能查到土星赤道风速吗"),
        Probe(Kind.NO_ANSWER, "What is the wavelength of the laser?"),
    )

    @Test
    fun measuresIndependentRecallAndNoAnswerFalsePositives() = runBlocking {
        val scope = "synthetic-holdout"
        fun path(id: String) = "/topics/$id.md"
        val ids = corpus.map { it.id }.toSet()
        assertEquals(corpus.size, ids.size)
        assertTrue(probes.all { (it.kind == Kind.NO_ANSWER) == (it.answer == null) })
        assertTrue(probes.mapNotNull { it.answer }.all { it in ids })
        assertEquals(probes.size, probes.map { it.query }.toSet().size)
        val dao = FakeMemoryDAO()
        dao.upsertFiles(corpus.map {
            MemoryFileEntity(scope, path(it.id), "---\ntitle: ${it.title}\n---\n\n${it.body}", 1_700_000_000_000L)
        })
        val repository = MemoryRepository(dao)
        val results = probes.map { probe ->
            val recall = repository.searchRecallWithDiagnostics(scope, probe.query, limit = 5)
            val paths = recall.files.map { it.path }
            val rank = probe.answer?.let { paths.indexOf(path(it)) + 1 } ?: 0
            assertTrue(paths.size <= 5)
            assertEquals(corpus.size, recall.considered)
            assertTrue(recall.pagesRead >= 4)
            val decisions = recall.decisions.filter {
                it.path in paths || it.path == probe.answer?.let(::path)
            }.map { "${it.path}:${it.outcome}:${it.score}" }
            println("RM-033 HOLDOUT ${probe.kind} query=${probe.query} expected=${probe.answer} " +
                "rank=$rank top5=$paths diagnostic=$decisions filtered=${recall.filterReasons}")
            Triple(probe.kind, rank, paths.isNotEmpty())
        }
        val labeled = results.filter { it.first != Kind.NO_ANSWER }
        val unanswered = results.filter { it.first == Kind.NO_ANSWER }
        val hits = labeled.count { it.second > 0 }
        val falsePositives = unanswered.count { it.third }
        for (kind in listOf(Kind.PARAPHRASE, Kind.CLOSE_DISTRACTOR)) {
            val group = labeled.filter { it.first == kind }
            println("RM-033 HOLDOUT $kind Recall@5=${group.count { it.second > 0 }}/${group.size}")
        }
        // A returned candidate is a false positive on an explicitly unanswerable query.
        // Report actual counts; the synthetic set is not a user-distribution acceptance gate.
        println("RM-033 HOLDOUT Recall@5=$hits/${labeled.size}; " +
            "no-answer false positives=$falsePositives/${unanswered.size}")
        // 2026-12-04 之前实测 4/6；属性约束（#558）补上价格/品牌/版权后为 1/6。
        // 剩下「东馆储物柜的备用钥匙」是同一实体未记录过的变体，词面无法判定；
        // 闸门固定为 1，不接受「只记录数字」的回归。
        assertTrue(
            "无答案误召回 $falsePositives/${unanswered.size}，不得回到 4/6 或继续增加",
            falsePositives <= 1,
        )
        // 召回下限：100 条独立集已经饱和到 100%，无法再发现召回退化；这份 18 条事实集是
        // 唯一还能测出退化的盲测，因此把当前实测值固定成下限，替换说法通道时不许悄悄掉。
        // 当前：整体 9/12、近义改写 3/6、近邻干扰 6/6。
        val paraphrases = results.filter { it.first == Kind.PARAPHRASE }
        val distractors = results.filter { it.first == Kind.CLOSE_DISTRACTOR }
        assertTrue(
            "Recall@5 退化：整体 $hits/${labeled.size}（下限 9/12）、" +
                "近义改写 ${paraphrases.count { it.second > 0 }}/${paraphrases.size}（下限 3/6）",
            hits >= 9 && paraphrases.count { it.second > 0 } >= 3,
        )
        assertTrue(
            "近邻干扰必须全中（当前 ${distractors.count { it.second > 0 }}/${distractors.size}）",
            distractors.all { it.second > 0 },
        )
    }
}
