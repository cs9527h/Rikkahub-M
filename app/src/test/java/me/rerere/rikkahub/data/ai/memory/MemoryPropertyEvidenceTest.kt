package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.model.MemoryFile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 属性「取值证据」的识别口径（RM-033 无答案识别的精度基础）。
 *
 * 背景：中文个人笔记里的数字多数写成中文（「月卡三百二」「年卡两千四」「花了八百六」）。
 * 旧实现只认阿拉伯数字，于是「车位一个月多少钱」这类问题把真正答了价格的记忆判成「没记价格」整条丢弃；
 * 反过来，把「标题沾主题」当成证据，又会让「洗衣机型号是多少」捡回一篇只讲排水的笔记。
 *
 * 这里锁住两条规则：
 * 1. 中文数字 + 货币/量词 = 价格证据；
 * 2. 数值型属性（价格/数量/型号/尺寸…）没有数值证据就是没记，不吃标题豁免。
 */
class MemoryPropertyEvidenceTest {
    private fun file(id: String, title: String, body: String) = MemoryFile(
        path = "/topics/$id.md",
        content = "---\ntitle: $title\n---\n\n$body",
        updatedAt = 1_700_000_000_000L,
    )

    private val parking = file("car-parking", "小区停车", "小区地面车位月卡三百二，地下车库要六百，物业在二号楼一层办")
    private val washer = file("home-washer", "洗衣机", "洗衣机排水慢是过滤网堵了，拧开右下角小盖清一下就好")
    private val address = file("parents-city", "父母居住地", "父母住在成都龙泉驿区，我周末常回去看望他们")

    private fun price(file: MemoryFile) = MemoryQueryProperties.evidenced(file, MemoryProperty.PRICE)

    @Test
    fun chineseNumeralsCountAsPriceEvidence() {
        assertTrue("「月卡三百二」「要六百」都是答了价格", price(parking))
    }

    @Test
    fun arabicMoneyStillCounts() {
        assertTrue(price(file("fee", "工本费", "补办工本费 20 元，当天能拿到")))
        assertTrue(price(file("free", "免费项目", "燃气安检免费，每年一次")))
    }

    @Test
    fun textWithoutAnyNumberIsNotPriceEvidence() {
        assertFalse("只讲故障处理，没有价格", price(washer))
    }

    @Test
    fun modelQuestionWithoutNumberIsMissing() {
        val query = MemoryRecallEngine.analyze("洗衣机的型号是多少")
        assertTrue("问题确实在问型号", MemoryProperty.MODEL in query.properties)
        assertTrue("记忆里没有任何型号证据", MemoryQueryProperties.missing(washer, query).contains(MemoryProperty.MODEL))
    }

    @Test
    fun administrativeDivisionCountsAsAddressEvidence() {
        val query = MemoryRecallEngine.analyze("爸妈现在定居在哪个区")
        assertTrue(MemoryProperty.ADDRESS in query.properties)
        assertTrue("「龙泉驿区」就是地址证据", MemoryQueryProperties.missing(address, query).isEmpty())
    }

    @Test
    fun numericPropertyIsNotRescuedByHeadingAlone() {
        // 标题命中「洗衣机」，但记忆里没有型号：数值型属性不允许靠标题豁免留在结果里。
        val ranked = MemoryRecallEngine.rank(
            listOf(washer),
            MemoryRecallEngine.analyze("洗衣机的型号是多少"),
            limit = 5,
        )
        assertTrue("没有型号证据就不该返回", ranked.isEmpty())
    }
}
