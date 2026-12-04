package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.model.MemoryFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-033 精度：查询要的取值形态（时间 / 数量 / 人物 / 地点）与「记忆里到底有没有这类取值」。
 *
 * 这组用例只锁机制，不锁评测分数：形态识别是通用的中文问法，不是「某条测试查询 → 某条记忆」的映射。
 */
class MemoryQueryShapesTest {

    private fun file(id: String, body: String) = MemoryFile(
        path = "/m/$id.md",
        content = "---\ntitle: $id\n---\n\n- [stated] $body",
        updatedAt = 1_700_000_000_000L,
    )

    @Test
    fun `time questions are recognised`() {
        assertTrue(AnswerShape.TIME in MemoryQueryShapes.of("末班车几点"))
        assertTrue(AnswerShape.TIME in MemoryQueryShapes.of("签证一般多久能下来"))
        assertFalse(AnswerShape.TIME in MemoryQueryShapes.of("机票怎么退"))
    }

    @Test
    fun `quantity person and place questions are recognised`() {
        assertTrue(AnswerShape.QUANTITY in MemoryQueryShapes.of("一次最多能借几本书"))
        assertTrue(AnswerShape.PERSON in MemoryQueryShapes.of("联系人是谁"))
        assertTrue(AnswerShape.PLACE in MemoryQueryShapes.of("体检中心在哪一层"))
    }

    @Test
    fun `time evidence accepts dates clock times and intervals`() {
        assertTrue(MemoryQueryShapes.evidenced(file("a", "每周一上午十点开站会"), AnswerShape.TIME))
        assertTrue(MemoryQueryShapes.evidenced(file("b", "全合成机油一万公里换一次"), AnswerShape.TIME))
        assertFalse(MemoryQueryShapes.evidenced(file("c", "净水器滤芯半年更换，先关进水三通"), AnswerShape.TIME))
    }

    @Test
    fun `place evidence accepts administrative addresses but not bare nouns`() {
        assertTrue(MemoryQueryShapes.evidenced(file("d", "父母住在成都龙泉驿区"), AnswerShape.PLACE))
        assertFalse(MemoryQueryShapes.evidenced(file("e", "路由器放在客厅电视柜上面"), AnswerShape.PLACE))
    }

    @Test
    fun `allMissing reports the shape only when no candidate can answer it`() {
        val recallQuery = MemoryRecallEngine.analyze("签证一般多久能下来")
        val none = listOf(file("f", "办签证打印近半年银行流水"), file("g", "签证照片要白底两寸"))
        assertEquals(listOf(AnswerShape.TIME), MemoryQueryShapes.allMissing(none, recallQuery))
        val one = none + file("h", "签证审核通常要等 2 周")
        assertTrue(MemoryQueryShapes.allMissing(one, recallQuery).isEmpty())
    }

    @Test
    fun `queries without a shape are never gated`() {
        val recallQuery = MemoryRecallEngine.analyze("打印机的纸怎么放")
        assertTrue(recallQuery.answerShapes.isEmpty())
        assertTrue(MemoryQueryShapes.allMissing(listOf(file("i", "随便一条笔记")), recallQuery).isEmpty())
    }
}
