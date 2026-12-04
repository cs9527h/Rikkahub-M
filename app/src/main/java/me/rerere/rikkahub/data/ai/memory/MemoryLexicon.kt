package me.rerere.rikkahub.data.ai.memory

import java.text.Normalizer
import java.util.Locale

/**
 * RM-033/RM-038：召回用的通用词表与「答案形状」判定。
 *
 * 这里只放**与具体评测语料无关**的语言资源：
 * - 通用功能词/度量词/属性词：用来识别哪些查询词只是「多少」「一般」「温度」这类套话，
 *   不能证明一次召回真的回答了问题；
 * - 通用同义/上下位概念组：把「乐器」和「吉他」、「外语」和「日语」、`price` 和「价格」
 *   归到同一个概念，解决换一种说法或跨语言就召回不到的问题；
 * - 答案形状：查询在问数字 / 时间 / 价格 / 利率 / 时长 / 联系方式 / 地点时，
 *   记忆正文必须真的有对应证据，否则宁可弃权，也不要把「实体相同、属性缺失」的笔记塞给模型。
 *
 * 约束：不包含任何「某条测试查询 → 某个答案文件」的映射，也不针对保留评测集调词表。
 */
internal enum class MemoryAnswerType(val label: String) {
    NUMBER("数字"),
    TIME("时间"),
    PRICE("价格"),
    RATE("利率/比例"),
    DURATION("时长"),
    CONTACT("联系方式"),
    PLACE("地点"),
}

internal data class MemoryConcept(val id: String, val terms: List<String>)

internal object MemoryLexicon {
    /**
     * 功能字：和 [MemoryRecallEngine] 的切词保持一致。由它们构成的二元组多半是跨词边界噪音。
     */
    private val functionChars: Set<Char> =
        "的了是我你他她它在有和与就都也还又很把被让给对从到为以于之而其这那个么什怎哪谁吗呢吧啊哦嗯要会能可需前后先再才只更最不没记得问过聊说忘回忆曾提起啥".toSet()

    /** 疑问、指代、时间套话：出现也不代表记忆回答了问题。 */
    private val genericWords = setOf(
        "什么", "怎么", "怎样", "如何", "哪些", "哪个", "哪里", "哪儿", "哪家", "哪位", "多少", "几个",
        "几本", "几次", "几位", "几天", "几年", "几号", "几点", "哪天", "哪年", "哪一层", "几层",
        "多大", "多高", "多重", "多远", "多久", "多长时间", "多长", "一般", "大概", "大约", "左右",
        "现在", "目前", "最近", "以前", "之前", "以后", "之后", "明天", "今天", "昨天", "下次", "上次",
        "时候", "时间", "日期", "情况", "东西", "事情", "问题", "方面", "地方", "附近", "周围",
        "一下", "一些", "一点", "这个", "那个", "这些", "那些", "我的", "你的", "我们", "你们",
        "可以", "需要", "应该", "是否", "有没有", "会不会", "能不能", "要不要", "是不是",
        "最好", "最多", "最少", "最大", "最小", "比较", "非常", "特别", "有点", "觉得", "知道",
        "帮我", "请问", "告诉", "记得", "聊过", "问过", "说过", "忘了", "回忆", "remember", "recall",
        "what", "how", "when", "where", "which", "who", "the", "and", "for", "can", "you", "that",
        "with", "about", "this", "before", "does", "have", "your", "was", "were", "are",
    )

    /** 度量/属性词：命中它们只能证明「问题里也提到了这个维度」，不能证明有答案。 */
    private val measureWords = setOf(
        "价格", "价钱", "票价", "费用", "收费", "成本", "多少钱", "贵不贵", "便宜",
        "品牌", "牌子", "厂商", "厂家", "哪家", "vendor", "brand",
        "版权", "著作权", "授权方", "copyright",
        "功率", "瓦数", "多少瓦", "watt", "power",
        "容量", "多少升", "装多少", "capacity",
        "时速", "转速", "风速", "速度", "speed",
        "尺寸", "直径", "长宽", "多长", "多宽", "多高", "size", "diameter",
        "重量", "多重", "克重", "weight",
        "型号", "规格", "model",
        "电话", "手机号", "联系方式", "邮箱", "phone", "email",
        "地址", "门牌", "address",
        "截止", "期限", "到期", "deadline",
        "作者", "谁写", "谁画", "author",
        "来源", "出处", "source",
        "数量", "多少个", "几瓶", "几盒", "quantity",
        "温度", "体温", "多少度", "temperature",
        "时间", "日期", "时候", "时长", "等待期", "有效期", "保质期", "利率", "汇率", "百分比",
        "分钟", "小时", "一次", "两次", "几次", "天", "年", "月", "日", "号", "次", "个", "本", "层", "元", "块", "度", "升", "克", "斤", "米", "公里",
    )

    /** 常见属性词里本来就可能出现在答案正文的单位，用于「记忆有没有回答这个属性」的证据判断。 */
    private val conceptGroups: List<MemoryConcept> = listOf(
        MemoryConcept("price", listOf("价格", "价钱", "票价", "费用", "收费", "成本", "多少钱", "price", "cost", "fee", "fare", "ticket", "how much")),
        MemoryConcept("bank", listOf("银行", "开户行", "工资卡", "bank")),
        MemoryConcept("insurance", listOf("保险", "保单", "医疗险", "insurance")),
        MemoryConcept("rent", listOf("房租", "租金", "租房", "rent")),
        MemoryConcept("loan", listOf("房贷", "贷款", "还款", "月供", "mortgage", "loan")),
        MemoryConcept("salary", listOf("工资", "薪水", "收入", "salary", "wage")),
        MemoryConcept("family-younger", listOf("妹妹", "弟弟", "晚辈", "孩子", "儿子", "女儿", "侄子", "侄女")),
        MemoryConcept("family-parents", listOf("父母", "爸妈", "妈妈", "爸爸", "长辈", "母亲", "父亲", "家长")),
        MemoryConcept("pet-cat", listOf("猫", "橘猫", "宠物", "cat")),
        MemoryConcept("allergy", listOf("过敏", "过敏原", "allergy")),
        MemoryConcept("coffee", listOf("咖啡", "coffee")),
        MemoryConcept("tea", listOf("茶", "乌龙茶", "茶叶", "tea")),
        MemoryConcept("spicy", listOf("辣", "辛辣", "辣椒", "花椒", "spicy")),
        MemoryConcept("breakfast", listOf("早餐", "早饭", "早点", "燕麦粥", "breakfast")),
        MemoryConcept("nuts", listOf("坚果", "干果", "扁桃仁", "杏仁", "零食", "nuts")),
        MemoryConcept("glasses", listOf("眼镜", "配镜", "验光", "度数", "散光", "glasses")),
        MemoryConcept("knee", listOf("膝盖", "旧伤", "膝盖伤", "knee")),
        MemoryConcept("sleep", listOf("失眠", "睡眠", "助眠", "睡前", "sleep")),
        MemoryConcept("birthday", listOf("生日", "出生日期", "birthday")),
        MemoryConcept("college", listOf("大学", "上学", "念书", "读大学", "专业", "college", "major")),
        MemoryConcept("foreign-language", listOf("外语", "日语", "英语", "韩语", "法语", "德语", "language", "english", "japanese", "korean")),
        MemoryConcept("instrument", listOf("乐器", "吉他", "钢琴", "小提琴", "二胡", "instrument", "guitar", "piano")),
        MemoryConcept("ball-sport", listOf("球类", "篮球", "足球", "排球", "羽毛球", "sport", "basketball", "football")),
        MemoryConcept("board-game", listOf("棋类", "象棋", "围棋", "国际象棋", "chess")),
        MemoryConcept("indoor-plant", listOf("绿植", "植物", "绿萝", "多肉", "plant")),
        MemoryConcept("lighting", listOf("照明", "灯泡", "灯具", "灯", "bulb", "lamp")),
        MemoryConcept("travel-doc", listOf("证件", "护照", "签注", "passport", "visa")),
        MemoryConcept("long-distance", listOf("长途", "列车", "高铁", "火车", "train")),
        MemoryConcept("floating-window", listOf("悬浮球", "小球", "浮层", "悬浮窗", "浮窗", "floating ball", "overlay")),
        MemoryConcept("font-size", listOf("字号", "字体大小", "字太小", "放大", "缩小", "font size")),
        MemoryConcept("accent-color", listOf("强调色", "主题色", "配色", "色板", "accent color", "theme color")),
        MemoryConcept("position", listOf("位置", "挪位置", "移动", "拖到", "放哪", "move", "position")),
        MemoryConcept("database-schema", listOf("表结构", "改表", "加字段", "清库", "数据库", "迁移", "database", "schema", "table")),
        MemoryConcept("build-release", listOf("打包", "发版", "发布", "构建", "abi", "release", "build", "package")),
        MemoryConcept("privacy", listOf("隐私", "收集", "遥测", "privacy", "telemetry")),
        MemoryConcept("speech-to-text", listOf("语音转写", "录音", "转写", "语音识别", "边说边转", "边录边转", "转录", "asr", "transcribe", "speech to text")),
        MemoryConcept("reporting", listOf("上报", "上报字段", "安装标识", "活跃日期", "统计", "reporting", "analytics")),
        MemoryConcept("close-ui", listOf("关闭", "关掉", "退出", "停用", "close", "disable")),
        MemoryConcept("work-stack", listOf("技术栈", "后端", "前端", "框架", "语言", "stack", "backend", "frontend")),
        MemoryConcept("commute", listOf("通勤", "上下班", "地铁", "公交", "commute", "subway")),
        MemoryConcept("standup", listOf("站会", "周会", "例会", "晨会", "standup")),
        MemoryConcept("report", listOf("季报", "季度报告", "月报", "报告", "report")),
        MemoryConcept("editor", listOf("编辑器", "代码编辑器", "ide", "vscode", "editor")),
        MemoryConcept("remote", listOf("远程办公", "居家办公", "在家办公", "remote")),
        MemoryConcept("basketball", listOf("篮球", "球类", "运动", "打球", "basketball")),
        MemoryConcept("guitar", listOf("吉他", "乐器", "指弹", "弹琴", "guitar")),
        MemoryConcept("photo", listOf("摄影", "拍照", "夜景", "相机", "三脚架", "photo", "camera")),
        MemoryConcept("chess", listOf("象棋", "国际象棋", "棋类", "下棋", "对弈", "chess")),
        MemoryConcept("plants", listOf("绿植", "植物", "绿萝", "多肉", "阳台", "浇水", "plant")),
        MemoryConcept("laundry", listOf("洗衣", "白色衣服", "白衣", "染色", "laundry")),
        MemoryConcept("bulb", listOf("灯泡", "照明", "玄关", "螺口", "e27", "bulb")),
        MemoryConcept("heater", listOf("热水器", "洗澡水", "燃气", "water heater")),
        MemoryConcept("trash", listOf("垃圾", "厨余", "回收", "trash")),
        MemoryConcept("keys", listOf("钥匙", "备用钥匙", "key")),
        MemoryConcept("passport", listOf("护照", "证件", "出入境", "passport")),
        MemoryConcept("travel", listOf("旅行", "旅游", "京都", "樱花", "travel", "kyoto")),
        MemoryConcept("train", listOf("高铁", "火车", "列车", "座位", "靠窗", "train")),
        MemoryConcept("carryon", listOf("登机箱", "行李", "托运", "液体", "carry-on", "luggage")),
        MemoryConcept("medical", listOf("医院", "就医", "挂号", "社区医院", "doctor", "hospital")),
        MemoryConcept("delivery", listOf("快递", "收件", "寄到", "包裹", "delivery", "parcel")),
        MemoryConcept("morning", listOf("起床", "早上", "晨起", "早晨", "morning")),
        MemoryConcept("grocery", listOf("超市", "采购", "买菜", "grocery", "supermarket")),
        MemoryConcept("walk", listOf("散步", "饭后", "晚饭后", "walk")),
        MemoryConcept("dark-theme", listOf("深色模式", "深色", "夜间模式", "明暗", "dark mode", "theme")),
        MemoryConcept("reading", listOf("阅读", "字号", "行距", "电子书", "reading", "font")),
        MemoryConcept("phone", listOf("手机", "安卓", "android", "phone")),
        MemoryConcept("music", listOf("民谣", "歌单", "播客", "音乐", "music", "podcast")),
        MemoryConcept("library", listOf("图书馆", "借书", "library")),
        MemoryConcept("wifi", listOf("wifi", "wi-fi", "无线网", "路由器", "密码", "password", "router")),
        MemoryConcept("printer", listOf("打印机", "卡纸", "打印", "printer")),
        MemoryConcept("washing-machine", listOf("洗衣机", "容量", "washing machine")),
        MemoryConcept("oven", listOf("烤箱", "预热", "烘焙", "oven")),
        MemoryConcept("stock", listOf("股票", "大盘", "股市", "stock")),
        MemoryConcept("vaccine", listOf("疫苗", "加强针", "vaccine")),
        MemoryConcept("movie", listOf("电影", "票房", "movie", "box office")),
        MemoryConcept("email-account", listOf("邮箱账号", "注册邮箱", "电子邮箱", "email account")),
        MemoryConcept("charging", listOf("充电桩", "电动车", "充电", "charging")),
        MemoryConcept("weather", listOf("下雪", "天气", "snow", "weather")),
        MemoryConcept("rate", listOf("利率", "汇率", "百分比", "收益率", "interest rate")),
        MemoryConcept("book", listOf("书", "读书", "笔记", "book")),
        MemoryConcept("exam", listOf("考试", "备考", "资格", "认证", "大纲", "exam", "certification")),
        MemoryConcept("landlord", listOf("房东", "报修", "landlord")),
        MemoryConcept("community", listOf("社区", "街道办", "community")),
        MemoryConcept("address", listOf("地址", "收件地址", "寄到", "address")),
    )

    /** 只保留非通用词的概念索引：功能词不能因为同义组把无关记忆拉进来。 */
    private val conceptIndex: List<Pair<MemoryConcept, List<String>>> by lazy {
        conceptGroups.map { concept ->
            concept to concept.terms
                .map { it.normalizeForRecall() }
                .filter { it.isNotEmpty() && !isGeneric(it) }
                .distinct()
        }
    }

    private val conceptById: Map<String, Pair<MemoryConcept, List<String>>> by lazy {
        conceptIndex.associateBy { it.first.id }
    }

    private val answerTypeRules: List<Pair<MemoryAnswerType, Regex>> = listOf(
        MemoryAnswerType.RATE to Regex("利率|汇率|百分比|百分之|几点几|几折|收益率|费率|interest rate"),
        MemoryAnswerType.PRICE to Regex("多少钱|价格|价钱|费用|票价|收费|成本|贵不贵|how much|price|cost|fee|fare|ticket"),
        MemoryAnswerType.CONTACT to Regex("电话|手机号|联系方式|邮箱|邮件地址|email|phone"),
        MemoryAnswerType.DURATION to Regex("多久|多长时间|时长|等待期|期限|有效期|保质期|保修期|duration"),
        MemoryAnswerType.TIME to Regex("哪天|什么时候|几点|几号|哪年|哪一年|截止|到期|deadline|when"),
        MemoryAnswerType.PLACE to Regex("哪里|哪儿|哪家|哪座|哪个区|哪一层|几层|地址|地点|where"),
        MemoryAnswerType.NUMBER to Regex("多少|几个|几本|几次|几位|多大|多高|多重|多远|多少度|几年|几个月|几岁|多少瓦|多少升"),
    )

    private val chineseNumber = Regex("[零〇一二两三四五六七八九十百千万亿]+")
    private val dateLike = Regex(
        "[零〇一二两三四五六七八九十百千万0-9]+(年|月|日|号|点|时|分|周|星期)|" +
            "今天|明天|昨天|后天|前天|周末|周一|周二|周三|周四|周五|周六|周日|春天|夏天|秋天|冬天",
    )
    private val priceEvidence = Regex("[¥￥]|[0-9零〇一二两三四五六七八九十百千万]+(元|块|角|钱)|价格|价钱|费用|票价|收费|成本|贵|便宜")
    private val rateEvidence = Regex("[%％]|百分之|利率|汇率|基点|bp|折")
    private val durationEvidence = Regex("[0-9零〇一二两三四五六七八九十百千万]+(天|年|月|小时|分钟|周|秒)|每天|每周|每月|每年|隔天|长期|短期|半天")
    private val placeEvidence = Regex("省|市|区|县|镇|街道|路|街|号|层|楼|旁边|附近|对面|站|机场|车站|大厅|银行|医院|学校|大学|公司|超市|商场|体育馆|广场|小区|渠道|官方")
    private val contactEvidence = Regex("电话|手机|联系方式|邮箱|email|phone|@|[0-9]{7,}")

    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT)

    private fun String.normalizeForRecall(): String = normalize(this)

    /** 这个查询词是否只是套话/度量/属性，不能当作「记忆回答了问题」的证据。 */
    fun isGeneric(term: String): Boolean {
        if (term.isEmpty()) return true
        if (term in genericWords || term in measureWords) return true
        // 全由功能字组成的二元组（「是不」「有没」「怎哪」）也是噪音
        if (term.length == 1 && term[0] in functionChars) return true
        if (term.length == 2 && term.all { it in functionChars }) return true
        if (term.length == 2 && term in genericBigrams) return true
        return false
    }

    private val genericBigrams: Set<String> by lazy {
        buildSet {
            for (word in genericWords + measureWords) {
                if (word.length < 2) continue
                for (i in 0..word.length - 2) add(word.substring(i, i + 2))
            }
            // 疑问代词/时间副词在真实问句里最常见的跨词二元组
            addAll(
                listOf(
                    "是不", "是什", "什么", "么样", "怎么", "怎样", "如何", "哪些", "哪个", "哪里",
                    "多少", "少钱", "几个", "几本", "几次", "几天", "几年", "几号", "几点", "哪天",
                    "多大", "多高", "多重", "多远", "多久", "多长", "一般", "大概", "大约", "左右",
                    "现在", "目前", "最近", "以前", "之前", "以后", "之后", "明天", "今天", "昨天",
                    "时候", "时间", "日期", "东西", "事情", "问题", "方面", "地方", "附近", "周围",
                    "可以", "需要", "应该", "是否", "有没", "没有", "会不", "不会", "能不", "不能",
                    "要不", "不要", "是不", "不是", "最好", "最多", "最少", "最大", "最小",
                )
            )
        }
    }

    /**
     * 文本包含哪些概念。只扫「非通用」词面，避免「温度」这种属性词把天气概念拉进任何暖通记忆。
     *
     * [bigrams] 是预先算好的汉字二元组；用它先做 O(1) 过滤，避免对每条记忆逐词扫描。
     */
    fun conceptsOf(
        text: String,
        bigrams: Set<String>,
        candidates: Collection<String>? = null,
    ): Set<String> {
        if (text.isEmpty()) return emptySet()
        val out = LinkedHashSet<String>()
        val groups = if (candidates == null) conceptIndex else candidates.mapNotNull { conceptById[it] }
        for ((concept, terms) in groups) {
            for (term in terms) {
                val hit = if (term.any { it.code > 0x7f }) {
                    if (term.length > 2 && term[0].toString() + term[1] !in bigrams) false
                    else text.containsRecallLexeme(term)
                } else {
                    text.containsRecallLexeme(term)
                }
                if (hit) {
                    out += concept.id
                    break
                }
            }
        }
        return out
    }

    /** 查询在问哪几类可验证的答案。没有明确问法时返回空集合（不做弃权约束）。 */
    fun answerTypes(normalizedQuery: String): Set<MemoryAnswerType> {
        if (normalizedQuery.isEmpty()) return emptySet()
        val out = LinkedHashSet<MemoryAnswerType>()
        for ((type, regex) in answerTypeRules) {
            if (regex.containsMatchIn(normalizedQuery)) out += type
        }
        return out
    }

    /** 记忆正文里有没有对应答案类型的证据。只做形状判断，不猜具体答案。 */
    fun hasAnswerEvidence(text: String, type: MemoryAnswerType): Boolean = when (type) {
        MemoryAnswerType.NUMBER -> chineseNumber.containsMatchIn(text) || Regex("[0-9]+").containsMatchIn(text)
        MemoryAnswerType.TIME -> dateLike.containsMatchIn(text)
        MemoryAnswerType.PRICE -> priceEvidence.containsMatchIn(text)
        MemoryAnswerType.RATE -> rateEvidence.containsMatchIn(text)
        MemoryAnswerType.DURATION -> durationEvidence.containsMatchIn(text)
        MemoryAnswerType.CONTACT -> contactEvidence.containsMatchIn(text)
        MemoryAnswerType.PLACE -> placeEvidence.containsMatchIn(text)
    }

    /** 概念扩展词：用于把「乐器」这样的上位词扩成「吉他」等具体说法，只取中文短词。 */
    fun expansionTermsFor(concepts: Set<String>, limit: Int = 16): Set<String> {
        if (concepts.isEmpty()) return emptySet()
        val out = LinkedHashSet<String>()
        for ((concept, terms) in conceptIndex) {
            if (concept.id !in concepts) continue
            for (term in terms) {
                if (term.length in 2..8 && term.any { it.code > 0x7f } && !isGeneric(term)) out += term
                if (out.size >= limit) return out
            }
        }
        return out
    }
}
