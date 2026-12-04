package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-033 主题通道（上位词 → 具体说法）与属性解析修正。
 *
 * 这里锁的是**机制**，不是指标：指标由 `Rm033IndependentEvalTest` 等集合上的评测产出，
 * 本文件只用几条自造的小语料说明「哪一类问法以前必然 miss、现在靠什么证据能命中」，
 * 以及「什么样的问法必须继续召回不到」，防止为了过集把闸门放开。
 */
class MemoryRecallConceptChannelTest {

    private val stamp = 1_750_000_000_000L

    private suspend fun daoOf(scope: String, notes: List<Triple<String, String, String>>): FakeMemoryDAO {
        val dao = FakeMemoryDAO()
        dao.upsertFiles(
            notes.map { (id, title, body) ->
                MemoryFileEntity(
                    scope,
                    "/topics/$id.md",
                    "---\ntitle: $title\n---\n\n$body",
                    stamp,
                )
            },
        )
        return dao
    }

    private fun top5(scope: String, notes: List<Triple<String, String, String>>, query: String): List<String> =
        runBlocking {
            MemoryRepository(daoOf(scope, notes)).searchRecallWithDiagnostics(scope, query, limit = 5)
                .files.map { it.path }
        }

    @Test
    fun `lexicon entries are usable and never single characters`() {
        val ids = MemoryLexicon.conceptIds()
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.size >= 20)
        // 单个汉字做证据等于「任何记忆都算命中」，主题通道会退化成无条件放行。
        for (id in ids) {
            assertTrue(id, MemoryLexicon.evidenceTermsOf(setOf(id)).isNotEmpty())
        }
        assertTrue(MemoryLexicon.conceptsInQuery("乐器学到什么阶段了").contains("instrument"))
        assertTrue(MemoryLexicon.conceptsInQuery("最近在学哪门外语").contains("foreign-language"))
        assertTrue(MemoryLexicon.conceptsInQuery("今天天气不错").isEmpty())
    }

    @Test
    fun `hypernym query finds the memory that only names the instance`() = runBlocking {
        val scope = "concept-hypernym"
        val notes = listOf(
            Triple("guitar", "练琴记录", "自学木吉他，目前在练一首指弹曲。"),
            Triple("grocery", "买菜清单", "周末去菜市场买西红柿和鸡蛋。"),
        )
        // 「乐器」和「木吉他」没有一个共同二元组，字面路径必然整条丢掉。
        assertEquals(listOf("/topics/guitar.md"), top5(scope, notes, "乐器学到什么阶段了，练的什么类型曲子"))
        assertEquals(listOf("/topics/guitar.md"), top5(scope, notes, "乐器自学进度与练习曲目类型"))
    }

    @Test
    fun `concept channel requires evidence on both sides`() = runBlocking {
        val scope = "concept-no-evidence"
        // 用户问的是「外语」，但记忆里只有一门语言的报名时间，没有任何语言名之外的证据时也不能乱召回：
        // 这里给的是完全无关的笔记，主题通道必须返回空，而不是把最近更新的那条顶上来。
        val notes = listOf(
            Triple("rent", "房租预算", "每月房租预算不超过三千五，费用包含水电。"),
            Triple("trunk", "行李箱", "登机箱里液体要装透明袋。"),
        )
        assertTrue(top5(scope, notes, "最近在学哪门外语，学到什么程度了").isEmpty())
    }

    @Test
    fun `concept hit is explained in diagnostics`() = runBlocking {
        val scope = "concept-reason"
        val dao = daoOf(scope, listOf(Triple("japanese", "日语学习", "在自学日语，目前背到 N2 词汇。")))
        val recall = MemoryRepository(dao).searchRecallWithDiagnostics(scope, "最近在学哪门外语", limit = 5)
        val decision = recall.decisions.first { it.path == "/topics/japanese.md" }
        assertTrue(decision.reason, decision.reason.contains("主题匹配"))
    }

    @Test
    fun `model code counts as model evidence`() = runBlocking {
        val scope = "property-model-code"
        val notes = listOf(
            Triple("bulb", "玄关灯泡", "玄关的灯泡是 E27 螺口，换灯泡之前先断电。"),
            Triple("belt", "腰带", "皮带挂在衣柜第二层。"),
        )
        // 「什么规格」问型号；记忆只写了编号（E27），以前因为没有「型号」二字被判成没答上。
        assertEquals(listOf("/topics/bulb.md"), top5(scope, notes, "进门那个灯泡是什么规格，换之前要做什么"))
    }

    @Test
    fun `duration question is not a dimension question`() = runBlocking {
        val scope = "property-duration"
        val notes = listOf(
            Triple("insurance", "医疗险", "买的是百万医疗险，保单等待期三十天。"),
            Triple("shoe", "鞋柜", "鞋柜最上层放换季的靴子。"),
        )
        // 「等待期有多长」问的是时长，不是尺寸。旧词表把「多长」当尺寸，把答得上的记忆整条拦掉。
        assertEquals(listOf("/topics/insurance.md"), top5(scope, notes, "买的什么保险，等待期有多长"))
    }

    @Test
    fun `deadline question still needs a stated period`() = runBlocking {
        val scope = "property-deadline"
        val notes = listOf(
            Triple("fold", "折页对齐", "折页以叼口为准，误差不超过 1 毫米。"),
            Triple("stack", "纸箱堆码", "纸箱最多叠五层，重箱在下、轻箱在上。"),
        )
        // 问保修期而记忆里没有任何期限说法：不能因为「折页」词面命中就把笔记当答案。
        assertTrue(top5(scope, notes, "折页机的保修期多长").isEmpty())
    }

    @Test
    fun `source question accepts a concrete channel`() = runBlocking {
        val scope = "property-source"
        val notes = listOf(
            Triple("phone", "安卓手机", "手机是安卓机型，应用只从官方渠道安装。"),
            Triple("passport", "护照换发", "护照快到期了，年底前要去出入境大厅申请换发。"),
            Triple("desk", "书桌整理", "书桌抽屉按线缆分类收纳。"),
        )
        val byChannel = top5(scope, notes, "移动设备系统与应用安装来源")
        assertEquals(listOf("/topics/phone.md"), byChannel)
        val byHall = top5(scope, notes, "旅行证件临期的办理渠道")
        assertEquals(listOf("/topics/passport.md"), byHall)
    }

    @Test
    fun `entity question is not answered by a preference note`() = runBlocking {
        val scope = "property-entity"
        val notes = listOf(
            Triple("spicy", "不吃辣", "饮食不吃辣，点菜时避开辣椒和花椒。"),
            Triple("doctor", "社区医院", "常去的社区医院在街道办旁边，挂号要带身份证。"),
        )
        // 「附近哪家火锅底料最辣」问的是一个具体商品/店家，个人记忆里只有「不吃辣」的偏好，
        // 主题通道会把「辣」对上，必须在属性闸门这一层被拦住，否则无答案题必然误召回。
        assertTrue(top5(scope, notes, "附近哪家火锅底料最辣最好吃").isEmpty())
        // 而「看病去哪一家」问的实体记忆里写了（社区医院），不能被同一条闸门误杀。
        assertEquals(listOf("/topics/doctor.md"), top5(scope, notes, "看病去哪一家，挂号要带什么"))
    }

    @Test
    fun `concept channel does not widen unrelated questions`() = runBlocking {
        val scope = "concept-precision"
        val notes = listOf(
            Triple("guitar", "练琴记录", "自学木吉他，目前在练一首指弹曲。"),
            Triple("spicy", "不吃辣", "饮食不吃辣，点菜时避开辣椒和花椒。"),
            Triple("bulb", "玄关灯泡", "玄关的灯泡是 E27 螺口，换灯泡之前先断电。"),
        )
        val probes = listOf(
            "火星表面平均温度是多少",
            "明天几点开会",
            "What is the wavelength of the laser?",
        )
        for (probe in probes) {
            val paths = top5(scope, notes, probe)
            assertFalse("$probe -> $paths", paths.isNotEmpty())
        }
    }
}
