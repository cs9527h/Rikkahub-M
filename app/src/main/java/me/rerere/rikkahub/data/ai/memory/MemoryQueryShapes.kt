package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.model.MemoryFile
import java.util.Locale

/**
 * 查询要的是「哪一种答案」。
 *
 * 词面召回只能证明「讲的是同一件事」，不能证明这条记忆里真的有用户问的那种取值。
 * 「地铁末班车几点」和一条写着「每月五号抄表」的租房笔记共享「点 / 五 / 号」这些字，
 * 字面覆盖不低，但那条笔记根本没有末班车时间；把它注进上下文，模型只能照着无关的数字答。
 *
 * 这里只做两件事，都不猜答案：
 * 1. [of] 识别问题在要哪一类取值（时间 / 数量 / 人物 / 地点）；
 * 2. [evidenced] 判断一条记忆里到底有没有这类取值的痕迹（日期、时刻、星期、数量词、姓氏、地名后缀）。
 *
 * 解码后的取值正确性由模型判断；这里只拦「问了某类取值、记忆里连一个该类取值都没有」的硬缺口。
 * 词表刻意只收通用写法，不收任何具体领域名词，避免把「某条测试查询 → 某个词」的映射写死。
 */
internal enum class AnswerShape(val label: String) {
    TIME("时间"),
    QUANTITY("数量"),
    PERSON("人物"),
    PLACE("地点"),
}

internal object MemoryQueryShapes {
    private val timeAsk = listOf(
        "什么时候", "哪天", "哪一天", "几号", "几点", "多久", "多长时间", "时长", "日期", "时间",
        "每周几", "星期几", "多久一次", "什么时候去", "何时",
    )
    private val quantityAsk = listOf(
        "多少", "几个", "几次", "几本", "几层", "几天", "几个月", "多大", "多长", "多久一次", "几次一次",
    )
    private val personAsk = listOf("谁", "叫什么", "名字", "姓名", "姓什么", "联系人")
    private val placeAsk = listOf(
        "哪家", "哪里", "哪儿", "在哪", "哪个区", "哪个城市", "哪座城市", "什么地方", "地址", "地段",
        "位置", "放哪", "藏在哪",
    )

    /**
     * 取值形态。数字同时接受阿拉伯数字与中文数字：「三月十二号」「十点」「两盘」都是时间/数量证据。
     */
    private const val NUMERAL = """(?:\d|[一二三四五六七八九十百千万零两]{1,4})"""
    private val timeEvidence = Regex(
        NUMERAL + """\s*(?:点|号|日|月|年)""" +
            "|周[一二三四五六日天]|星期[一二三四五六日天]|每天|每周|每月|每年" +
            "|上午|下午|中午|晚上|早上|凌晨|傍晚|月底|年底|周末" +
            """|\d+\s*(?:分钟|小时|天|周|个月)""",
    )
    private val quantityEvidence = Regex(
        NUMERAL + """\s*(?:个|只|瓶|盒|件|张|份|次|本|层|岁|元|块|度|寸|升|公里|斤|把|杯|碗)""" + """|\d""",
    )
    private val personEvidence = Regex("""姓[\u4e00-\u9fff]|叫[\u4e00-\u9fff]{1,3}|名字|本人""")
    private val placeEvidence = Regex(
        """[\u4e00-\u9fff]{2,}(?:区|市|路|街|镇|小区|大厦|广场|医院|学校|大学)|旁边|附近|楼下|门外|街道|前台|门口|楼上|楼下""",
    )

    /** 查询要的答案形态；同一类只记一次。 */
    fun of(normalizedQuery: String): Set<AnswerShape> {
        if (normalizedQuery.isEmpty()) return emptySet()
        val out = LinkedHashSet<AnswerShape>()
        if (timeAsk.any { normalizedQuery.containsRecallLexeme(it) }) out += AnswerShape.TIME
        if (quantityAsk.any { normalizedQuery.containsRecallLexeme(it) }) out += AnswerShape.QUANTITY
        if (personAsk.any { normalizedQuery.containsRecallLexeme(it) }) out += AnswerShape.PERSON
        if (placeAsk.any { normalizedQuery.containsRecallLexeme(it) }) out += AnswerShape.PLACE
        return out
    }

    /** 这条记忆里有没有该类取值的痕迹。 */
    fun evidenced(file: MemoryFile, shape: AnswerShape): Boolean {
        val text = listOf(file.title, file.description, file.aliases.joinToString(" "), file.recallBody)
            .joinToString(" ")
            .lowercase(Locale.ROOT)
        return when (shape) {
            AnswerShape.TIME -> timeEvidence.containsMatchIn(text)
            AnswerShape.QUANTITY -> quantityEvidence.containsMatchIn(text)
            AnswerShape.PERSON -> personEvidence.containsMatchIn(text)
            AnswerShape.PLACE -> placeEvidence.containsMatchIn(text)
        }
    }

    /** 查询问了、但这条记忆没有任何该类取值。 */
    fun missing(file: MemoryFile, query: RecallQuery): List<AnswerShape> {
        if (query.answerShapes.isEmpty()) return emptyList()
        return query.answerShapes.filterNot { evidenced(file, it) }
    }

    /**
     * 最靠前的记忆完全没有回答所问的取值形态时，这一轮宁可返回空。
     *
     * 只在「整条结果里没有任何一条带该类取值」时弃答，避免因为某一条记忆写法朴素、没写数字，
     * 就把同主题里确实写了取值的其它记忆一起丢掉。
     */
    fun allMissing(files: List<MemoryFile>, query: RecallQuery): List<AnswerShape> {
        if (query.answerShapes.isEmpty() || files.isEmpty()) return emptyList()
        return query.answerShapes.filter { shape -> files.none { evidenced(it, shape) } }
    }
}
