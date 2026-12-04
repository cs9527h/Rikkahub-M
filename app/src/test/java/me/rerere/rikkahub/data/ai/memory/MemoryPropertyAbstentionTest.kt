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
 * RM-033 属性精度约束。
 *
 * 记忆里只有实体、没有问题所问的属性时，纯词面打分会把「同一个实体」当成「回答了问题」。
 * 这里锁住三件事：
 * 1. 问了属性、记忆确实没提，且标题也没命中 → 不召回（宁缺勿错）；
 * 2. 语料里有真正回答了该属性的记忆 → 那条照常召回，不因约束被误杀；
 * 3. 属性用别的说法写在正文里（强调色 / 费用）→ 视为已提到，不误杀。
 */
class MemoryPropertyAbstentionTest {
    private val stamp = 1_700_000_000_000L

    private fun file(id: String, title: String, body: String, description: String = title) = MemoryFile(
        path = "/topics/$id.md",
        content = "---\ntitle: $title\ndescription: $description\n---\n\n$body",
        updatedAt = stamp,
    )

    private val ramp = file("ferry-bike", "河渡载车", "带自行车坐渡船要走货运坡道，前轮先上。")
    private val fare = file("ferry-fare", "河渡票价", "单人票两块，带自行车加收一块。")
    private val blanket = file("safety", "排练室安全器材", "鼓房门后有橙色灭火毯，每月检查一次。")
    private val update = file("update", "应用更新", "优先查 GitHub Release，失败再切国内镜像。", "应用内更新检查与下载源")
    private val theme = file("theme", "主题外观", "主题设置里可以自定义强调色，颜色跟随浅色与深色。")
    private val chart = file("chart", "纸地图整理", "纸质航线图展开平放在无酸档案盒里。")

    @Test
    fun propertyAskedButAbsentDropsEntityOnlyCandidate() {
        val corpus = listOf(ramp, blanket, update, theme, chart)
        assertTrue("同一实体的规则说明仍要召回", recalled(corpus, "带自行车坐渡船走哪个坡道").contains("/topics/ferry-bike.md"))
        assertTrue(
            "问价格、记忆里没有价格 → 只提到自行车的记忆不该被当成答案",
            "/topics/ferry-bike.md" !in recalled(corpus, "渡船上的自行车票多少钱"),
        )
        assertTrue(
            "问品牌、记忆里没有品牌 → 安全器材不该被当成答案",
            recalled(corpus, "鼓房的灭火毯是哪个品牌").isEmpty(),
        )
        assertTrue(
            "问版权、记忆里没有版权 → 纸质航线图不该被当成答案",
            recalled(corpus, "纸质航线图的版权是谁的").isEmpty(),
        )
    }

    @Test
    fun realAnswerSurvivesBecausePropertyIsMentioned() {
        val corpus = listOf(ramp, fare)
        val hits = recalled(corpus, "渡船上的自行车票多少钱")
        assertEquals("有票价记忆时应召回票价那条", listOf("/topics/ferry-fare.md"), hits)
    }

    @Test
    fun headingAnchorKeepsTopicallyCorrectMemoryForDifferentWording() {
        val corpus = listOf(update, theme)
        assertTrue(
            "『走哪个地址』用 GitHub Release 回答，标题命中更新主题，不应弃权",
            recalled(corpus, "检查更新走哪个地址").contains("/topics/update.md"),
        )
        assertTrue(
            "『颜色』由正文的强调色回答，不应被属性约束误杀",
            recalled(corpus, "颜色能自己调吗").contains("/topics/theme.md"),
        )
    }

    @Test
    fun diagnosticsExplainTheMissingProperty() = runBlocking {
        val scope = "property-abstention"
        val dao = FakeMemoryDAO()
        dao.upsertFiles(listOf(ramp, blanket).map {
            MemoryFileEntity(scope, it.path, it.content, it.updatedAt)
        })
        val result = MemoryRepository(dao).searchRecallWithDiagnostics(scope, "鼓房的灭火毯是哪个品牌", limit = 5)
        assertTrue("没有任何记忆提到品牌", result.files.isEmpty())
        val reasons = result.filterReasons.entries.joinToString { "${it.key}=${it.value}" }
        assertTrue("应记录缺少的属性而不是笼统的『内容不相关』：$reasons", reasons.contains("缺少属性：品牌"))
        assertTrue(
            "决策样本应给出可解释的丢弃原因",
            result.decisions.any {
                it.outcome == RecallOutcome.FILTERED_UNANSWERABLE_PROPERTY && it.reason.contains("品牌")
            },
        )
    }

    private fun recalled(corpus: List<MemoryFile>, query: String): List<String> =
        MemoryRecallEngine.rank(corpus, MemoryRecallEngine.analyze(query), limit = 5).map { it.file.path }
}
