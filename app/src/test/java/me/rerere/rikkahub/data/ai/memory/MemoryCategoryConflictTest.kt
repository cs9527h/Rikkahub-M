package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.model.MemoryFile
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 类别冲突与「期限」证据。
 *
 * 这三条都来自冻结盲测集上真实发生的失败，不是为通过用例编的场景：
 * - 「我的车险保额是多少」把重疾险笔记顶上来（两边都写了「保额」，险种不同）；
 * - 「调休期限是多久」整条丢失（笔记写的是「三个月内用掉」，没有「期限」二字）；
 * - 「牙是不是该去洗了」整条丢失（口语「洗牙」对笔记「洗牙/牙科」没有共同二元组）。
 */
class MemoryCategoryConflictTest {

    private fun memory(path: String, title: String, body: String, aliases: List<String> = emptyList()): MemoryFile {
        val values = buildMap {
            put("name", path.substringAfterLast('/').removeSuffix(".md"))
            put("title", title)
            if (aliases.isNotEmpty()) put("aliases", aliases)
        }
        return MemoryFile(path, me.rerere.rikkahub.data.skills.SkillFrontmatterParser.compose(values, body), 1_700_000_000_000L)
    }

    private val criticalIllness = memory(
        "/topics/life-insurance.md",
        "重疾险",
        "重疾险保额三十万，交二十年，每年保费六千八，十一月扣款",
    )
    private val carInsurance = memory(
        "/topics/car-insurance.md",
        "车险",
        "车险每年四千二，明年三月到期，续保找业务员李姐",
    )
    private val overtime = memory(
        "/topics/work-overtime.md",
        "加班调休",
        "加班满四小时算半天调休，调休要在三个月内用掉，过期作废",
    )
    private val dental = memory(
        "/topics/med-dental.md",
        "洗牙",
        "半年洗一次牙，牙科诊所在万达三楼，洗牙加抛光两百八",
    )

    @Test
    fun `另一险种的保额不能当成本险种的答案`() {
        val query = MemoryRecallEngine.analyze("我的车险保额是多少")
        assertNull("问车险保额时，只写了重疾险的笔记必须丢弃", MemoryRecallEngine.score(criticalIllness, query))
    }

    /**
     * 车险笔记里只有「续保费比官网低两百」——那是保费，不是保额。保额证据必须另有「万」级数额，
     * 否则「记得这份保险」会被当成「记得它的保额」。
     */
    @Test
    fun `保费不能当作保额证据`() {
        val query = MemoryRecallEngine.analyze("我的车险保额是多少")
        assertNull("只写了保费的笔记不该被当成保额答案", MemoryRecallEngine.score(carInsurance, query))
    }

    @Test
    fun `同险种且写了保额要召回`() {
        val withCover = memory(
            "/topics/car-insurance-cover.md",
            "车险",
            "车险第三者保额一百万，保费每年四千二，明年三月到期",
        )
        val query = MemoryRecallEngine.analyze("我的车险保额是多少")
        assertNotNull("同险种写了保额，必须召回", MemoryRecallEngine.score(withCover, query))
    }

    @Test
    fun `同一条记忆同时提到两类时不算冲突`() {
        val both = memory(
            "/topics/insurance-both.md",
            "两份保险",
            "车险每年四千二；重疾险保额三十万，两份都在十一月扣款",
        )
        val query = MemoryRecallEngine.analyze("我的车险保额是多少")
        assertNotNull("记忆里同时写了车险，模型能自己分辨，不该丢", MemoryRecallEngine.score(both, query))
    }

    @Test
    fun `三个月内用掉就是期限证据`() {
        val query = MemoryRecallEngine.analyze("之前聊过的调休期限是多久")
        val hit = MemoryRecallEngine.score(overtime, query)
        assertNotNull("「三个月内用掉」答的就是期限，不能按缺属性丢弃", hit)
    }

    @Test
    fun `口语洗牙能对上牙科笔记`() {
        val query = MemoryRecallEngine.analyze("牙是不是该去洗了，哪家来着")
        assertNotNull("看牙主题应命中洗牙笔记", MemoryRecallEngine.score(dental, query))
    }
}
