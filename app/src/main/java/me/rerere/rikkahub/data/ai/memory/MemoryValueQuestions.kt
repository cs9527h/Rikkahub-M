package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.model.MemoryFile

/**
 * 取值型属性问法：查询在问一个**量**（多少度 / 多少公里 / 利率几 / 几号），而不是在问「有没有这件事」。
 *
 * 与 [MemoryQueryProperties] 的分工：
 * - `MemoryQueryProperties` 判的是「记忆有没有提到这类属性」——只要出现「价格」两个字就算提过；
 * - 这里判的是**记忆有没有给出取值**——必须出现数字+单位、百分比或日期。这是两种不同的精确度：
 *   「房贷利率是浮动加点，每年一月重定价」提到了利率，但**没有给出任何取值**，
 *   回答不了「现在的房贷基准利率是几点几」。
 *
 * 为什么单独成文件而不再往 [MemoryQueryProperties] 里加：那条链上的属性「命中即保留」有标题豁免，
 * 直接改会改变既有验收用例的语义。这里只在「查询明确问取值」时生效，且**有取值绝不弃权**。
 *
 * 词表是通用物理/金融量纲词（温度、利率、价格、时长、重量、容量、长度、年龄、日期、数量），
 * 不是「某条查询 → 某个文件」的映射；判定完全在记忆侧做字符串形态匹配。
 */
internal enum class MemoryQuantity(
    val label: String,
    /** 查询里的属性说法（用户怎么问） */
    val terms: List<String>,
    /** 记忆里的取值形态：数字 + 单位、百分比、日期。只认形态，不认「提到了这类属性」。 */
    val valuePattern: Regex,
) {
    TEMPERATURE(
        "温度",
        listOf("温度", "几度", "多少度"),
        Regex("""\d+\s*(?:度|℃|摄氏度)|[一二三四五六七八九十百]+\s*度"""),
    ),
    RATE(
        "利率",
        listOf("利率", "汇率", "费率", "利息"),
        Regex("""\d+(?:\.\d+)?\s*(?:%|％|个百分点|个点|基点)|百分之[一二三四五六七八九十点]+"""),
    ),
    PRICE(
        "价格",
        listOf("价格", "多少钱", "费用", "票价", "单价", "租金", "保费"),
        Regex("""(?:¥|￥|\d+(?:\.\d+)?\s*(?:元|块|角|万))|[零一二三四五六七八九十百千万两]{2,}\s*(?:元|块)"""),
    ),
    DURATION(
        "时长",
        listOf("多久", "多长时间", "时长", "几小时", "几分钟"),
        Regex("""\d+\s*(?:小时|分钟|天|个月|年|周|秒)|[一二三四五六七八九十两]+\s*(?:小时|分钟|天|个月|年)"""),
    ),
    WEIGHT(
        "重量",
        listOf("体重", "多重", "重量", "几公斤", "几斤"),
        Regex("""\d+(?:\.\d+)?\s*(?:kg|公斤|斤|克|g)\b?""", RegexOption.IGNORE_CASE),
    ),
    CAPACITY(
        "容量",
        listOf("容量", "多少升", "装多少"),
        Regex("""\d+(?:\.\d+)?\s*(?:l|ml|升|毫升)""", RegexOption.IGNORE_CASE),
    ),
    DISTANCE(
        "长度或里程",
        listOf("多长", "多高", "多远", "高度", "长度", "里程", "跑多远", "续航"),
        Regex("""\d+(?:\.\d+)?\s*(?:mm|cm|km|m|毫米|厘米|米|公里)""", RegexOption.IGNORE_CASE),
    ),
    AGE(
        "年龄",
        listOf("几岁", "年龄", "多大"),
        Regex("""\d+\s*(?:岁|个月)|[一二三四五六七八九十]+\s*岁"""),
    ),
    DATE(
        "日期",
        listOf("几号", "哪天", "什么日期", "几月"),
        Regex("""\d{1,2}\s*[月号日]|[一二三四五六七八九十]{1,3}\s*[月号日]"""),
    ),
    QUANTITY(
        "数量",
        listOf("多少个", "多少次", "几瓶", "几盒", "数量"),
        Regex("""\d+\s*(?:个|次|瓶|盒|件|张|份)|[一二三四五六七八九十]{1,3}\s*(?:个|次|瓶|盒|件|张|份)"""),
    ),
    ;

    /** 记忆里到底有没有给出取值（数字+单位 / 百分比 / 日期），只看形态。 */
    fun evidencedIn(text: String): Boolean = valuePattern.containsMatchIn(text.lowercase(java.util.Locale.ROOT))
}

internal object MemoryValueQuestions {
    /** 取值提问特征：没有这些说法时，问的是「有没有 / 是什么」，不是「是多少」。 */
    private val valueQuestionMarkers = listOf(
        "多少", "几", "多大", "多高", "多长", "多远", "多重", "多久", "什么时候", "哪天", "什么日期",
    )

    /**
     * 查询是否在问某个量纲的取值。
     *
     * 取**最早出现**的那个属性说法，保证判定确定（同一句话里问两个量时不做多重弃权，
     * 避免把「保额多少、保费多少」这类复合问题整条丢掉）。
     */
    fun of(normalizedQuery: String): MemoryQuantity? {
        if (normalizedQuery.isEmpty()) return null
        if (valueQuestionMarkers.none { it in normalizedQuery }) return null
        var best: MemoryQuantity? = null
        var bestAt = Int.MAX_VALUE
        for (quantity in MemoryQuantity.entries) {
            for (term in quantity.terms) {
                val at = normalizedQuery.indexOf(term)
                if (at in 0 until bestAt) {
                    bestAt = at
                    best = quantity
                }
            }
        }
        return best
    }

    /**
     * 记忆有没有给出这个量的取值。
     *
     * 只看标题 + 正文，不看路径；取值必须真的出现（数字+单位 / 百分比 / 日期），
     * 只提到属性名（「利率」「温度」）不算——那正是「提到了但没记下」的情况。
     */
    fun evidenced(file: MemoryFile, quantity: MemoryQuantity): Boolean {
        val text = (file.headingText + " " + file.recallBody).lowercase(java.util.Locale.ROOT)
        return quantity.evidencedIn(text)
    }
}
