package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.model.MemoryFile
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 同领域不同实体：结构判定而不是商品词表。
 *
 * 来自冻结验收集的真实误召回：「运动相机的价格是多少」召回了只写「二手相机」的笔记。
 * 两条共享「相机」，词面覆盖率足够，但问的不是同一类东西。
 */
class MemoryEntityScopeTest {
    private fun memory(path: String, title: String, body: String) = MemoryFile(
        path = path,
        content = "---\ntitle: $title\n---\n\n$body",
        updatedAt = 1_700_000_000_000L,
    )

    private val secondHandCamera = memory(
        "/topics/resale-camera.md",
        "二手相机",
        "旧富士 XT20 挂闲鱼卖，标价三千二，面交在地铁站",
    )

    @Test
    fun differentSubtypeIsRejected() {
        val query = MemoryRecallEngine.analyze("运动相机的价格是多少")
        assertNotNull(MemoryEntityScope.conflictReason(query, secondHandCamera))
        assertNull(MemoryRecallEngine.score(secondHandCamera, query))
    }

    @Test
    fun sameSubtypeIsAllowed() {
        val query = MemoryRecallEngine.analyze("二手相机卖多少钱")
        assertNull(MemoryEntityScope.conflictReason(query, secondHandCamera))
    }

    @Test
    fun bareHeadNounIsAllowed() {
        val query = MemoryRecallEngine.analyze("相机多少钱")
        assertNull(MemoryEntityScope.conflictReason(query, secondHandCamera))
    }

    @Test
    fun verbBeforeHeadIsNotASubtype() {
        val export = memory("/topics/export-pdf.md", "PDF 导出", "会话可以导出为 PDF，保留图片排版。")
        val query = MemoryRecallEngine.analyze("支持导出 PDF 吗")
        assertNull(MemoryEntityScope.conflictReason(query, export))
    }

    @Test
    fun headingPrefixThatIsAlsoInQueryIsNotAConflict() {
        val project = memory("/topics/project.md", "工程约定", "工程整体约定：提交前跑单测，接口变更要同步文档。")
        val query = MemoryRecallEngine.analyze("工程整体约定有哪些")
        assertNull(MemoryEntityScope.conflictReason(query, project))
    }

    @Test
    fun headNounAtHeadingStartIsNotAConflict() {
        val insurance = memory("/topics/car-insurance.md", "车险", "车险每年四千二，明年三月到期")
        val query = MemoryRecallEngine.analyze("车险保费多少钱")
        assertNull(MemoryEntityScope.conflictReason(query, insurance))
    }
}
