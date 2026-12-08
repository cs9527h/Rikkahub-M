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

    @Test
    fun recipeQuantitiesAreNotPriceEvidence() {
        val beans = file("coffee-bean", "咖啡豆", "手冲用浅烘耶加雪菲，一次十五克粉配二百五十克水，水温九十二度")
        assertFalse("配方里的克数与温度不是价格", price(beans))
    }

    @Test
    fun issuedCountsAnswerRemainingQuantity() {
        val hk = file("doc-hk", "港澳通行证", "港澳通行证签注一次，去香港要在口岸自助机续签")
        val query = MemoryRecallEngine.analyze("港澳通行证签注还剩几次")
        assertTrue(MemoryProperty.REMAINING in query.properties)
        assertTrue(MemoryQueryProperties.missing(hk, query).isEmpty())
    }

    @Test
    fun qualitativeWeightAnswersCount() {
        val gym = file("gym-plan", "训练计划", "一周练三次，推拉腿分化，深蹲从空杆练起")
        val query = MemoryRecallEngine.analyze("深蹲从多少重量开始")
        assertTrue(MemoryProperty.WEIGHT in query.properties)
        assertTrue("「空杆」就是重量答案", MemoryQueryProperties.missing(gym, query).isEmpty())
    }

    @Test
    fun brandWrittenAsProperNounCounts() {
        val formula = file("baby-formula", "奶粉", "宝宝喝的是爱他美卓萃二段，一箱六罐，每罐八百克")
        val query = MemoryRecallEngine.analyze("宝宝喝哪个牌子的奶粉")
        assertTrue(MemoryProperty.BRAND in query.properties)
        assertTrue("专名形态回答了品牌", MemoryQueryProperties.missing(formula, query).isEmpty())
        assertTrue("品牌问题不再额外要求「具体对象」", MemoryProperty.ENTITY !in query.properties)
    }

    @Test
    fun descriptorsAndOrdinalsAreNotBrands() {
        val router = file("router", "路由器", "路由器放在客厅电视柜上，管理地址是 192.168.1.1")
        val curtain = file("curtain", "窗帘", "买的时候要选加长款，颜色跟沙发接近")
        val social = file("social", "社保", "换成了第三代社保卡，药店能直接刷")
        for ((note, query) in listOf(
            router to "路由器是什么牌子",
            curtain to "窗帘是什么牌子",
            social to "社保卡是什么牌子",
        )) {
            assertTrue("${note.path} 没有品牌专名", MemoryQueryProperties.missing(note, MemoryRecallEngine.analyze(query)).contains(MemoryProperty.BRAND))
        }
    }

    @Test
    fun brandEvidenceOnAnotherProductDoesNotAnswerTheQuestion() {
        val petFood = file("pet-food", "猫粮牌子", "家里猫吃的是渴望六种鱼，五公斤装能吃一个半月")
        for (question in listOf("空调是什么牌子的", "路由器是什么牌子")) {
            val ranked = MemoryRecallEngine.rank(listOf(petFood), MemoryRecallEngine.analyze(question), limit = 5)
            assertTrue("「$question」不该命中猫粮笔记", ranked.isEmpty())
        }
    }

    @Test
    fun waterIsNotABrand() {
        val water = file("water", "饮水", "平时喝的是热水，杯子放在桌上")
        val query = MemoryRecallEngine.analyze("喝什么牌子的水")
        assertTrue(MemoryQueryProperties.missing(water, query).contains(MemoryProperty.BRAND))
    }
}
