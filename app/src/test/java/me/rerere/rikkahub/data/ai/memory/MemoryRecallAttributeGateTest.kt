package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-033 属性门禁：问题在问价格/品牌/联系方式/负责人，而记忆里只有实体、没有对应属性值时，
 * 不再把「字面很像但不是答案」的记忆送进上下文。
 *
 * 这组用例的每条记忆都同时断言两个方向：该拦的拦住、该给的仍然给——只测「不再误召回」很容易
 * 用一句 `return emptyList()` 骗过去。
 */
class MemoryRecallAttributeGateTest {
    private val fresh = System.currentTimeMillis()

    private fun file(id: String, title: String, body: String) = MemoryFile(
        path = "/topics/$id.md",
        content = "---\ntitle: $title\n---\n\n$body",
        updatedAt = fresh,
    )

    private val ferry = file("ferry-bike", "河渡载车", "带自行车坐渡船要走货运坡道，前轮先上。")
    private val ferryPrice = file(
        "ferry-price",
        "河渡票价",
        "带自行车坐渡船票价 5 元，走货运坡道，前轮先上。",
    )
    private val blanket = file("sound-safety", "排练室安全器材", "鼓房门后有橙色灭火毯，每月检查一次。")
    private val blanketBrand = file(
        "sound-brand",
        "灭火毯型号",
        "鼓房门后的橙色灭火毯型号安泰 AT-2，每月检查一次。",
    )
    private val locker = file("north-locker", "陶艺柜钥匙", "北馆的陶艺储物柜钥匙交给值班窑工，周二领取。")
    private val archive = file("archive-paper", "纸地图整理", "纸质航线图展开平放在无酸档案盒里。")

    private fun rank(query: String, files: List<MemoryFile>): List<String> =
        MemoryRecallEngine.rank(files, MemoryRecallEngine.analyze(query), limit = 5).map { it.file.path }

    @Test
    fun priceQuestionDropsEntityOnlyMemoryAndKeepsAmount() {
        val paths = rank("渡船上的自行车票多少钱", listOf(ferry, ferryPrice))
        assertEquals(listOf(ferryPrice.path), paths)
    }

    @Test
    fun priceQuestionWithNoAnswerReturnsNothing() {
        assertTrue(rank("渡船上的自行车票多少钱", listOf(ferry)).isEmpty())
    }

    @Test
    fun currencyLookalikeIsNotPriceEvidence() {
        val periodic = file("periodic", "元素周期表", "元素周期表按原子序数排列，共 118 号元素。")
        assertTrue(rank("打印一张元素周期表多少钱", listOf(periodic)).isEmpty())
    }

    @Test
    fun brandQuestionDropsMemoryWithoutBrandOrModel() {
        assertEquals(
            listOf(blanketBrand.path),
            rank("鼓房的灭火毯是哪个品牌", listOf(blanket, blanketBrand)),
        )
        assertTrue(rank("鼓房的灭火毯是哪个品牌", listOf(blanket)).isEmpty())
    }

    @Test
    fun personQuestionDropsMemoryWithoutOwnerButKeepsCustodian() {
        assertTrue(rank("纸质航线图的版权是谁的", listOf(archive)).isEmpty())
        assertEquals(listOf(locker.path), rank("北馆储物柜钥匙找哪位", listOf(locker)))
    }

    @Test
    fun queryWithoutAttributeIsNotGated() {
        // 问的是「走哪个坡道」，记忆里确实有坡道；没有价格证据也必须给出来
        assertEquals(listOf(ferry.path), rank("带自行车坐渡船走哪个坡道", listOf(ferry)))
    }

    @Test
    fun partialAnswerIsStillReturned() {
        // 一句话问两件事，记忆只答上价格：属于部分答案，不能因为缺品牌就丢掉
        val paths = rank("渡船票多少钱，灭火毯是什么品牌", listOf(ferryPrice))
        assertEquals(listOf(ferryPrice.path), paths)
    }

    @Test
    fun broadQuestionSkipsAttributeGate() {
        val query = MemoryRecallEngine.analyze("渡船").copy(
            broad = true,
            attributes = setOf(RecallAttribute.PRICE),
        )
        val hits = MemoryRecallEngine.rank(listOf(ferry, ferryPrice), query, limit = 3)
        assertTrue("宽泛问题不该被属性门禁清空", hits.any { it.file.path == ferry.path })
    }

    @Test
    fun repositoryReportsMissingAttributeInsteadOfPlainIrrelevance() = runBlocking {
        val scope = "attribute-gate"
        val dao = FakeMemoryDAO()
        dao.upsertFiles(
            listOf(ferry, blanket).map {
                MemoryFileEntity(scope, it.path, it.content, it.updatedAt)
            },
        )
        val repository = MemoryRepository(dao)
        val result = repository.searchRecallWithDiagnostics(scope, "渡船上的自行车票多少钱", limit = 5)
        assertTrue(result.files.isEmpty())
        assertTrue(
            "诊断里要能看出是缺属性，而不是笼统的「不相关」",
            (result.filterReasons["缺少所问属性"] ?: 0) >= 1,
        )
        val decision = result.decisions.first { it.path == ferry.path }
        assertTrue(decision.reason.contains("价格"))
    }

    @Test
    fun attributesAreDetectedFromQuestionOnly() {
        assertEquals(emptySet<RecallAttribute>(), MemoryRecallAttributes.asked("带自行车坐渡船走哪个坡道"))
        assertEquals(setOf(RecallAttribute.PRICE), MemoryRecallAttributes.asked("渡船票多少钱"))
        assertEquals(setOf(RecallAttribute.BRAND), MemoryRecallAttributes.asked("灭火毯什么型号"))
        assertTrue(RecallAttribute.PERSON in MemoryRecallAttributes.asked("这个版权是谁的"))
    }
}
