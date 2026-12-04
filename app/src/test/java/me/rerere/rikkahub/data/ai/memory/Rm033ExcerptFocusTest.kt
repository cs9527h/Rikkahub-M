package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.MemoryFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-033：召回命中的记忆文件里，**注入的到底是哪几条**。
 *
 * 生产里的记忆文件按领域落盘（`/topics/food.md`、`/topics/schedule.md`…），整理流程不断往里追加，
 * 于是同一个文件里并排着多条互不相干的事实。旧实现无条件取正文开头的 1 250 字符，造成两个与
 * 问题本身无关的真实缺陷：
 *
 * 1. 截断：答案条目排在 1 250 字符之后时永远进不了上下文——检索报告「命中 /topics/food.md」，
 *    模型却看不到那条事实，用户侧表现为「它明明记得，却答不出来」；
 * 2. 串味：与当前问题无关的条目一起被注入，既白花 Token，也会让模型把别的事实当成这一问的背景。
 *
 * 本用例用一份普通的多条目记忆文件独立复现这两个缺陷，并在同一次调用里对比两组数字：
 * 旧行为 == `recallExcerpts(files, maxChars)`（query 为空，与修复前逐字节一致），
 * 新行为 == `recallExcerpts(files, maxChars, query)`（按本轮问题挑条目）。
 * 断言只看「答案条目在不在」「无关条目在不在」，不使用任何评测语料的答案映射。
 */
class Rm033ExcerptFocusTest {

    private companion object {
        /** 每条补充事实大约 30 个字符；48 条足以把答案条目推到 1 250 字符之外。 */
        const val FILLER_BULLETS = 48
    }

    /** 跨主题的追加式事实，模拟一个文件里越攒越多、彼此无关的条目。 */
    private val fillerFacts: List<String> = listOf(
        "不吃香菜，点火锅、外卖都会单独备注不要放香菜",
        "早餐固定吃燕麦粥，另外加一个水煮蛋",
        "坚果当作零食，扁桃仁一次只抓一小把",
        "只喝乌龙茶，不碰含糖饮料，家里常备一个茶叶罐",
        "饮食不吃辣，点菜时避开辣椒和花椒",
        "周三和周五在家远程办公，不去公司坐班",
        "每周六下午去小区体育馆打一次篮球",
        "自学木吉他，目前在练一首指弹曲",
        "阳台养了绿萝和多肉，多肉大概两周浇一次水",
        "白色衣服要单独洗，别和深色毛巾混在一起染色",
        "玄关的灯泡是 E27 螺口，换灯泡之前先断电",
        "燃气热水器冬天调到四十二度，洗澡不会忽冷忽热",
        "厨余垃圾每晚下楼顺手丢掉，纸箱压扁放门口回收",
        "上下班坐地铁二号线，单程大约四十分钟",
        "每周一上午十点开团队站会，提前写好上周小结",
        "季度报告每月二十五号截止，留两天时间校对",
        "写代码习惯用 VS Code，装了语法检查相关插件",
        "护照快到期，年底前要去出入境大厅申请换发",
        "出差坐高铁喜欢选靠窗的位置，方便放包",
        "二十寸登机箱不能托运，液体要装进透明袋子",
        "工资卡是招商银行，房贷还款日在每月十号",
        "每月房租预算不超过三千五，费用包含水电",
        "买的是百万医疗险，保单等待期三十天",
        "在自学日语，目前背到 N2 词汇",
        "正在读《设计中的设计》，读书笔记做了一半",
        "准备考系统架构师，大纲里有分布式缓存这一章",
        "房东姓周，家里报修直接打他手机",
        "常去的社区医院在街道办旁边，挂号要带身份证",
        "常用快递寄到公司前台，收件人写本人",
        "早上七点半起床，先喝一杯水再吃早餐",
        "周日傍晚去超市买够一周吃的菜",
        "晚饭后散步二十分钟，绕小区走两圈",
        "手机和电脑界面都开深色模式，夜里看着不刺眼",
        "阅读类应用字号调到最大，行距也放宽一些",
        "手机是安卓机型，应用只从官方渠道安装",
        "通勤路上听民谣歌单，语速慢的播客留到周末听",
        "家里的橘猫叫年糕，三岁，很怕洗澡",
        "父母住在成都龙泉驿区，周末常回去看望他们",
        "妹妹在杭州读大学，专业是临床医学",
        "妈妈生日是三月十二号，每年要提前给她订蛋糕",
        "团队后端用 Java 写接口，前端页面是 Vue3",
        "膝盖有旧伤，跑步只走塑胶跑道",
        "失眠那阵子睡前一小时不看手机，卧室保持黑暗",
        "近视六百度，配眼镜时要把散光度数一起告诉验光师",
        "下午三点以后喝咖啡容易偏头疼，只放在上午喝",
        "喜欢拍城市夜景，出门会带上三脚架",
        "下国际象棋，每周跟棋友在线上对弈两盘",
        "上次去京都住在祇园附近，春天樱花季游客很多",
    )

    /**
     * 一份普通的追加式记忆文件：多条互不相干的事实，答案条目排在最后。
     * 与任何评测语料无关，只是按生产里的记忆文件形状造出来。
     */
    private val foodMemory: MemoryFile = run {
        val body = buildString {
            appendLine("---")
            appendLine("title: 饮食与习惯")
            appendLine("---")
            appendLine()
            fillerFacts.take(FILLER_BULLETS).forEach { appendLine("- [stated] $it") }
            appendLine("- [stated] 对花生严重过敏，在外吃饭要先确认菜品里有没有花生成分")
        }
        MemoryFile("/topics/food.md", body, 1_700_000_000_000L)
    }

    private val answerBullet = "对花生严重过敏"
    private val unrelatedBullets = listOf("燕麦粥", "扁桃仁", "E27 螺口", "厨余垃圾", "指弹曲")

    private fun excerptOf(query: String): String = checkNotNull(
        recallExcerpts(listOf(foodMemory), maxChars = 4_000, query = query).singleOrNull(),
    ).content

    @Test
    fun `the answer entry past the old character cap is injected once the query is known`() {
        val query = "我对花生过敏，在外面吃饭要注意什么"
        val legacy = recallExcerpts(listOf(foodMemory), maxChars = 4_000).single().content
        val focused = excerptOf(query)

        println(
            "RM-033 EXCERPT legacyChars=${legacy.length} focusedChars=${focused.length} " +
                "bodyChars=${foodMemory.recallBody.length}",
        )
        // 旧行为（== 修复前）：答案被 1 250 字符的截断挡在外面
        assertFalse("旧实现必须复现截断缺陷，否则这条用例没测到东西", legacy.contains(answerBullet))
        // 新行为：答案条目必须进来
        assertTrue("命中文件里靠后的答案必须被注入：$focused", focused.contains(answerBullet))
        assertEquals("正文里的原文不能被改写", 1, focused.lines().count { it.contains(answerBullet) })
    }

    @Test
    fun `entries unrelated to the question are not injected from the same file`() {
        val query = "我对花生过敏，在外面吃饭要注意什么"
        val legacy = recallExcerpts(listOf(foodMemory), maxChars = 4_000).single().content
        val focused = excerptOf(query)

        val legacyNoise = unrelatedBullets.count { it in legacy }
        val focusedNoise = unrelatedBullets.count { it in focused }
        println(
            "RM-033 EXCERPT legacyNoise=$legacyNoise/${unrelatedBullets.size} " +
                "focusedNoise=$focusedNoise/${unrelatedBullets.size}",
        )
        assertTrue("旧实现里这些无关条目都在（串味复现）", legacyNoise == unrelatedBullets.size)
        assertEquals("按问题挑条目后，无关条目一条都不进上下文", 0, focusedNoise)
    }

    @Test
    fun `a memory whose wording shares nothing with the query keeps its whole body`() {
        // 词面完全对不上（这份文件里没有「屏幕」「反光」这些词，只有单个「看」字重合）：
        // 不能凭单个汉字就挑行，更不能把正文清空，退回整段头截断
        val focused = excerptOf("屏幕反光看不清字")
        assertTrue(focused.isNotBlank())
        assertTrue("词面命中不到任何条目时保持整段", focused.length > 600)
    }

    @Test
    fun `a heading line and its explanation stay in the same block`() {
        // 一条事实常常写成「标题行 + 说明行」，中间没有空行。逐行挑会把说明行当无关内容丢掉，
        // 表现为「文件命中了，注入里却没有那句话」——这里锁住整块保留。
        val file = MemoryFile(
            "/topics/observatory.md",
            "---\ntitle: 观测台\n---\n\n# observatory aperture configuration\nSynthetic A updated.",
            1_700_000_000_000L,
        )
        val focused = checkNotNull(
            recallExcerpts(listOf(file), maxChars = 4_000, query = "observatory aperture configuration")
                .singleOrNull(),
        ).content
        assertTrue(focused.contains("# observatory aperture configuration"))
        assertTrue("同一块里的说明必须一起保留：$focused", focused.contains("Synthetic A updated."))
    }

    @Test
    fun `a markdown heading is kept as context for the section it introduces`() {
        val file = MemoryFile(
            "/topics/sections.md",
            "---\ntitle: 分节\n---\n\n## 饮食禁忌\n- [stated] 对花生严重过敏，外卖要备注\n\n## 出行安排\n- [stated] 每周六下午去打篮球",
            1_700_000_000_000L,
        )
        val focused = checkNotNull(
            recallExcerpts(listOf(file), maxChars = 4_000, query = "我对花生过敏，外卖要注意什么").singleOrNull(),
        ).content
        assertTrue("选中条目所在小节的标题要留下：$focused", focused.contains("## 饮食禁忌"))
        assertTrue(focused.contains("对花生严重过敏"))
        assertFalse("没被选中的小节连同标题一起丢掉", focused.contains("## 出行安排"))
        assertFalse(focused.contains("打篮球"))
    }

    @Test
    fun `a single paragraph body is never cut in the middle`() {
        val body = "---\ntitle: 一段话\n---\n\n" + "这段话没有任何换行，讲的是同一件事。".repeat(20)
        val file = MemoryFile("/topics/one-paragraph.md", body, 1_700_000_000_000L)
        val focused = checkNotNull(
            recallExcerpts(listOf(file), maxChars = 4_000, query = "这段话讲的是什么").singleOrNull(),
        ).content
        assertTrue(focused.startsWith("这段话没有任何换行"))
        assertEquals("单段正文不能被挑行逻辑切开", 1, focused.lines().size)
    }

    @Test
    fun `the same query always yields the same excerpt`() {
        val query = "我对花生过敏，在外面吃饭要注意什么"
        assertEquals(excerptOf(query), excerptOf(query))
    }

    @Test
    fun `focused excerpts leave room for later files within the same budget`() {
        val extra = (1..3).map { index ->
            MemoryFile(
                "/topics/other-$index.md",
                "---\ntitle: 其他 $index\n---\n\n- [stated] 无关事实 $index",
                1_700_000_000_000L,
            )
        }
        val files = listOf(foodMemory) + extra
        val legacy = recallExcerpts(files, maxChars = 4_000)
        val focused = recallExcerpts(files, maxChars = 4_000, query = "我对花生过敏，在外面吃饭要注意什么")
        println("RM-033 EXCERPT files legacy=${legacy.size} focused=${focused.size}")
        assertTrue("挑条目后同样的预算能装下不少于旧行为的文件数", focused.size >= legacy.size)
        assertTrue("答案文件必须在注入列表里", focused.any { it.content.contains(answerBullet) })
    }

    @Test
    fun `preferences stay whole while recalled memories are focused`() = runTest {
        val preferences = MemoryFile(
            MemoryFile.PREFERENCES_PATH,
            "---\ntitle: 偏好\n---\n\n" + (1..12).joinToString("\n") { "- 偏好条目 $it：保持简洁" },
            1_700_000_000_000L,
        )
        val store = object : MemoryRecallStore {
            override suspend fun search(scope: String, query: String): RecallResult = RecallResult(
                files = listOf(foodMemory),
                considered = 1,
                filtered = 0,
                query = query,
                broad = false,
                filterReasons = emptyMap(),
            )

            override suspend fun file(scope: String, path: String): MemoryFile? =
                preferences.takeIf { path == MemoryFile.PREFERENCES_PATH }
        }
        val assistant = Assistant(name = "focus", enableMemory = true)
        val injection = checkNotNull(
            buildRecallInjection(assistant, "我对花生过敏，在外面吃饭要注意什么", hasTools = false, store = store),
        )
        assertTrue("偏好文件每轮都整段注入", injection.prompt.contains("偏好条目 12"))
        assertTrue("召回到的记忆按问题挑条目", injection.prompt.contains(answerBullet))
        assertFalse("召回到的记忆里无关条目不该进来", injection.prompt.contains("E27 螺口"))
        assertEquals(2, injection.excerpts.size)
        println("RM-033 EXCERPT promptChars=${injection.prompt.length} excerpts=${injection.excerpts.size}")
    }
}
