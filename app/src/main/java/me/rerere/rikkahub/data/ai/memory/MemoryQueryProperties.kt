package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.model.MemoryFile
import java.util.Locale

/**
 * 查询在问「哪一类属性」。
 *
 * 纯词面召回的结构性缺陷：记忆里只有实体、没有问题所问的属性时，字面仍然很像。
 * 例如问「渡船上的自行车票多少钱」，记忆写的是「带自行车坐渡船要走货运坡道」——
 * 实体（渡船/自行车）命中，但「票价」在记忆里根本没有，任何词面打分都无法回答它。
 *
 * 这里不猜答案，也不做「某条评测查询 → 某组同义词」的映射；只识别通用属性名，
 * 并在打分时加一条精度约束：**问题问了属性、记忆里又没有任何该类属性的词时，
 * 这条记忆必须靠标题命中才能留下**。标题命中说明它本身讲的就是这个主题，
 * 模型仍可据此回答「记得这件事，但没记过价格」；只有正文顺带提到实体则直接丢弃，
 * 避免把答非所问的记忆塞进上下文、把上下文预算花在错误的地方。
 */
internal enum class MemoryProperty(val label: String) {
    PRICE("价格"),
    BRAND("品牌"),
    COPYRIGHT("版权"),
    POWER("功率"),
    CAPACITY("容量"),
    SPEED("速度"),
    DIMENSION("尺寸"),
    WEIGHT("重量"),
    MODEL("型号"),
    CONTACT("联系方式"),
    ADDRESS("地址"),
    DEADLINE("期限"),
    AUTHOR("作者"),
    SOURCE("来源"),
    COLOR("颜色"),
    QUANTITY("数量"),

    /** 油耗 / 电耗这类消耗量：答案一定是个数值，没有数值就是没记。 */
    CONSUMPTION("消耗量"),

    /**
     * 「赚了多少 / 收益 / 利润」问的是这笔钱**产生了什么**，不是投入了多少。
     *
     * 与价格分开的原因：基金定投的「每月一千块」是投入，不是收益。把它当成价格证据，
     * 「基金去年赚了多少钱」就会命中那条只写了定投金额的笔记，答案正好答非所问。
     */
    RETURN("收益"),

    /**
     * 保额：与「价格」分开。
     *
     * 车险笔记里写着「续保费比官网低两百」，那是保费；用户问「我的车险保额是多少」时，
     * 保费证据满足不了保额。两者都由数字表达、都落在保险语境里，只有拆成两个属性才分得开。
     */
    SUM_INSURED("保额"),

    /** 证件/账户编号：答案一定是一串数字或字母，笔记里只有「护照放在抽屉」不算记了号码。 */
    ID_NUMBER("编号"),

    /**
     * 剩余数量：与「数量」分开。
     *
     * 「私教课买了十节」回答的是总数，不是「还剩几节」。数量词表混在一起时，
     * 只要笔记写过一个数字就被当成答得上，误召回和漏召回会同时出现。
     */
    REMAINING("剩余数量"),

    /**
     * 「哪家/哪款/哪个牌子」问的是一个**具体实体**（店、型号、平台）。
     * 个人记忆里答得上的前提是它真的写过某个实体名，只写偏好不算答案。
     */
    ENTITY("具体对象"),

    /** 密码与口令：账号出现不代表记过改密码的方法。 */
    PASSWORD("密码"),

    /**
     * 生物识别解锁。只收「指纹解锁 / 面容识别」这类完整说法：
     * 证书「指纹」、凭据「指纹」是另一回事，不能因为两个字相同就把发布笔记当成解锁说明。
     */
    BIOMETRIC("指纹或面容解锁"),
}

internal object MemoryQueryProperties {
    /**
     * 通用属性词表。只收不会跨领域误伤的词：
     * 「升级/迁移」「多大/多久」这类在别的话题里也常用的说法不收。
     */
    private val terms: Map<MemoryProperty, List<String>> = mapOf(
        MemoryProperty.PRICE to listOf(
            "价格", "价钱", "票价", "费用", "收费", "成本", "多少钱", "贵不贵", "金额", "余额", "报价",
            "花了多少", "price", "cost", "fare", "fee",
        ),
        MemoryProperty.BRAND to listOf("品牌", "牌子", "厂商", "厂家", "brand", "manufacturer"),
        MemoryProperty.COPYRIGHT to listOf("版权", "著作权", "授权方", "copyright"),
        MemoryProperty.POWER to listOf("功率", "瓦数", "多少瓦", "watt", "power"),
        MemoryProperty.CAPACITY to listOf("容量", "多少升", "装多少", "capacity"),
        MemoryProperty.SPEED to listOf("风速", "时速", "转速", "速度", "speed"),
        // 「多长」既问尺寸也问时长（「等待期有多长」「保修期多长」），不收；只留明确的尺寸说法。
        MemoryProperty.DIMENSION to listOf("尺寸", "直径", "长宽", "多宽", "多高", "长几厘米", "size", "diameter"),
        MemoryProperty.WEIGHT to listOf(
            "重量", "多重", "克重", "weight",
            // 重量答案不一定带数字：健身房笔记写「深蹲从空杆练起」「徒手」「自重」都在回答重量问题。
            "空杆", "空杠", "徒手", "自重", "杠铃", "哑铃", "壶铃", "配重", "片重",
        ),
        MemoryProperty.MODEL to listOf("型号", "规格", "model"),
        MemoryProperty.CONTACT to listOf("电话", "手机号", "联系方式", "邮箱", "phone", "email"),
        MemoryProperty.ADDRESS to listOf("地址", "门牌", "哪个区", "在哪个区", "在哪儿", "什么地方", "address"),
        // 「保修期/有效期/等待期多长」问的是某个期限的长度：要求记忆里真的写了那个期限，
        // 给出具体天数不算（「每两周翻一次」这类周期不是期限证据）。
        MemoryProperty.DEADLINE to listOf(
            "截止", "期限", "到期", "保修期", "有效期", "等待期", "保质期", "deadline", "warranty",
        ),
        MemoryProperty.AUTHOR to listOf("作者", "谁写", "谁画", "author"),
        // 「办理渠道」的答案往往写成具体去处（大厅/窗口/柜台/小程序），不一定出现「渠道」二字。
        MemoryProperty.SOURCE to listOf(
            "来源", "出处", "渠道", "商店", "应用商店", "官网",
            "大厅", "窗口", "柜台", "小程序", "自助机",
            "source", "channel",
        ),
        MemoryProperty.ENTITY to listOf("哪家", "哪一家", "哪一间", "哪款", "哪个牌子", "什么牌子", "哪个平台", "哪一家店"),
        MemoryProperty.COLOR to listOf("颜色", "色号", "强调色", "配色", "色板", "color", "theme color"),
        MemoryProperty.QUANTITY to listOf("数量", "多少个", "几瓶", "几盒", "quantity"),
        MemoryProperty.CONSUMPTION to listOf("油耗", "耗油", "百公里几个油", "耗电", "电耗", "能耗", "续航"),
        // 只收「收益/利润」这类名词与完整的「赚了/挣了」说法：单字「赚」会跟上「赚到了经验」
        // 这种非金钱语境撞车，宁可漏也别把投入金额当成收益。
        MemoryProperty.RETURN to listOf(
            "收益", "收益率", "赚了多少", "赚了多少了", "赚了", "挣了多少", "盈利", "利润", "分红", "利息", "回报",
        ),
        MemoryProperty.SUM_INSURED to listOf("保额", "理赔额度", "赔付上限", "身故保额", "医疗保额"),
        MemoryProperty.REMAINING to listOf(
            // 不收裸「剩下」：「厨房里剩下的垃圾怎么处理」是「其余的」，不是剩余数量。
            "还剩", "剩余", "剩几次", "剩几节", "剩多少", "还能用几次",
        ),
        MemoryProperty.ID_NUMBER to listOf(
            "编号", "号码", "证件号", "卡号", "账号", "护照号", "社保号", "流水号",
        ),
        MemoryProperty.PASSWORD to listOf("密码", "口令", "passcode"),
        MemoryProperty.BIOMETRIC to listOf(
            "指纹解锁", "面容解锁", "人脸解锁", "虹膜解锁", "指纹识别", "面容识别", "生物识别",
        ),
    )

    /**
     * 属性的「取值」形态：记了「5 元」而没有写「票价」两个字，仍然是答了价格。
     *
     * 只按属性词判断会把答得上的记忆也丢掉（旧实现「有没有出现『价格』这个词」）。
     * 这里只收单位明确的形态，避免把编号、版本号当成数量或尺寸。
     */
    private val valuePatterns: Map<MemoryProperty, Regex> = mapOf(
        // 中文数字同样算价格证据：「月卡三百二」「洗牙加抛光两百八」「年卡两千四」都是答了价格，
        // 只认阿拉伯数字会把绝大多数中文个人笔记判成「没记价格」，进而把正确答案整条丢掉。
        MemoryProperty.PRICE to Regex(
            """(?:¥|￥|\d+(?:\.\d+)?\s*(?:元|块|角|美元|欧元|日元|港币))|免费|打折|折扣|""" +
                """[零一二三四五六七八九十百千万两]{2,}\s*(?:元|块|角)|""" +
                // 「月卡三百二」「剪发三十」：中文数额写在分句末尾时就是价格；而「二百五十克水」
                // 「九十二度」的数额后面紧跟单位，不是钱。只认分句边界，避免把配方/温度当价格。
                """[零一二三四五六七八九十百千万两]{3,}(?=\s*(?:[，。；、！？\n]|$|左右|出头|整|多|块|元))|""" +
                // 「工本费二十」「押金三百」「服务费 15」：钱先说名目、数额在后，中间没有单位词。
                // 只认「费/价」紧跟数字或中文数字，避免把「免费」「费用明细」这种没有数额的说法算成价格。
                """(?:费|价|押金|标价|票价|售价|月卡|年卡|会员卡|卡费|成本|收费|租金|学费)\s*(?:\d{1,}|[零一二三四五六七八九十百千万两]{2,})|""" +
                // 「私教课一节两百」「剪发一次三十」：量词后直接跟中文数额，就是单价。
                // 不收没有量词的裸数字，避免把「二十天」「三小时」当成价格。
                """(?:一|每)\s*(?:节|次|个|杯|份|小时|晚|斤)\s*(?:\d{1,}|[零一二三四五六七八九十百千万两]{2,})""" +
                """(?!\s*(?:克|度|天|人|次|年|月|周|秒|分|升|毫升|公里|斤))""",
        ),
        MemoryProperty.POWER to Regex("""\d+(?:\.\d+)?\s*(?:w|瓦)""", RegexOption.IGNORE_CASE),
        MemoryProperty.CAPACITY to Regex("""\d+(?:\.\d+)?\s*(?:l|ml|升|毫升)""", RegexOption.IGNORE_CASE),
        MemoryProperty.SPEED to Regex("""\d+(?:\.\d+)?\s*(?:m/s|km/h|节|转/分)""", RegexOption.IGNORE_CASE),
        MemoryProperty.DIMENSION to Regex("""\d+(?:\.\d+)?\s*(?:mm|cm|寸|英寸)""", RegexOption.IGNORE_CASE),
        // Latin units must end before another Latin letter: 16 GB is storage, not 16 g.
        // A CJK suffix is valid ("3kg重") and spelled-out grams remain recognized.
        MemoryProperty.WEIGHT to Regex(
            """\d+(?:\.\d+)?\s*(?:(?:kgs?|gms?|g|(?:kilo)?grams?)(?![a-z])|克|千克|斤)""",
            RegexOption.IGNORE_CASE,
        ),
        // 编号形态本身就是型号证据：玄关灯泡「E27 螺口」没有「型号」两个字，但答的就是规格。
        // 只认「字母+数字」或「数字+字母」的短编号，避免把普通数字当成型号。
        MemoryProperty.MODEL to Regex("""(?:[a-z]{1,4}[-_]?\d{2,4}\b|\b\d{2,4}[a-z]{1,3}\b)""", RegexOption.IGNORE_CASE),
        // 具体对象：实体名本身就是证据（社区医院、招商银行、官方渠道…）。
        // 「店/馆/院/楼」单字也要收：「轮胎店」「游泳馆」「万达三楼」都只写去处，不写「门店」「商场」。
        // 这几个字单独出现时是场所名词的一部分，不会被当成「店铺这个词」本身误判。
        MemoryProperty.ENTITY to Regex(
            """医院|银行|超市|药店|诊所|学校|大学|车站|机场|商场|门店|平台|渠道|品牌|官网|公司|影院|餐厅|酒店|店|馆|院|楼""",
        ),
        // 「调休要在三个月内用掉」没有「期限/到期」四个字，但它答的就是期限。
        // 只认「数 + 月/天/周/年 + 内」这种时长写法：周期（每两周一次）不算期限证据。
        MemoryProperty.DEADLINE to Regex(
            """(?:\d+|[零一二三四五六七八九十两]{1,3})\s*个?\s*(?:月|天|周|年)\s*(?:内|之内|以内)""",
        ),
        // 保额证据：写了「三十万」「一百万」这种以万为单位的数额，就是记过保额。
        MemoryProperty.SUM_INSURED to Regex(
            """(?:\d+(?:\.\d+)?\s*万|[零一二三四五六七八九十百千万两]{1,}\s*万)""",
        ),
        // 编号证据：6 位以上连续数字（护照/卡号/流水号），或字母+数字的证件号写法。
        // 门槛放在 6 位是为了避开年份：护照笔记里的「2029 年到期」是日期，不是证件号。
        // 剩余证据：必须出现「还剩/剩余/剩下」+ 数额，只写总数不算。
        MemoryProperty.REMAINING to Regex(
            """(?:还剩|剩余|剩下|剩)\s*(?:\d+|\s*[零一二三四五六七八九十百两]{1,})\s*(?:次|节|个|张|瓶|盒|份|桶|升|天|个月|年)?""" +
                // 「签注一次」「充值三次」：不是「还剩」，但发放的次数本身就是可用的剩余次数。
                // 只认发放类动词，避免把「洗牙一次三十」这种单价当成剩余次数。
                """|(?:签注|签|办|充值|充|赠|送|含|限|领)\s*[，。；]?\s*(?:一|二|两|三|四|五|六|七|八|九|十|\d+)\s*次""",
        ),
        MemoryProperty.ID_NUMBER to Regex("""\d{6,}|[a-z]{1,3}\d{5,}""", RegexOption.IGNORE_CASE),
        MemoryProperty.QUANTITY to Regex("""\d+\s*(?:个|只|瓶|盒|件|张|份)|[零一二三四五六七八九十百千万两]{2,}\s*(?:个|只|瓶|盒|件|张|份|节|次)"""),
        MemoryProperty.CONSUMPTION to Regex("""\d+(?:\.\d+)?\s*(?:l/100km|l|升|度|千瓦时)""", RegexOption.IGNORE_CASE),
        MemoryProperty.CONTACT to Regex("""[\w.+-]+@[\w-]+\.[\w.-]+"""),
        // 地址证据：行政区划与门牌写法本身就是答案（「成都龙泉驿区」「二号楼一层」「E27 螺口」不算地址）。
        MemoryProperty.ADDRESS to Regex("""[\u4e00-\u9fa5]{2,}(?:省|市|区|县|镇|乡|街|路|巷|弄|号|村|大道)"""),
    )

    /**
     * 品牌专名的通用形态：个人笔记写牌子极少写「品牌」两个字，通常是
     * 「喝的是爱他美卓萃二段」「用的是海露滴眼液」——专名紧跟在「是/用/喝/买」后面，
     * 后面跟段位/型号/系列标记。这条不依赖任何品牌词表，问「什么牌子」时先看这个形态；
     * 没有该形态就不放行，避免把「喝的是热水」当成回答了品牌。
     */
    private val PROPER_NOUN = Regex(
        """(?:是|叫|用|喝|吃|买|穿|戴|选|装|换|配|办)(?:的)?(?:是)?\s*""" +
            """([\u4e00-\u9fa5]{2,10})(?:牌|系列|段|代)"""
    )

    /** 专名首字/正文里出现这些字时是描述或指代（「第三代」「北区三号」「的时候」），不是牌子。 */
    private val PROPER_NOUN_STOP: Set<Char> = setOf(
        '的', '了', '是', '第', '成', '加', '北', '南', '东', '西', '上', '下', '前', '后', '左', '右',
        '零', '一', '二', '三', '四', '五', '六', '七', '八', '九', '十', '百', '千', '万',
    )

    /**
     * 品牌专名形态：`喝的是爱他美卓萃二段`、`换的是海露系列`。
     *
     * 只收 `牌/系列/段/代` 四个段位标记，且名字里不能出现指代/序数字；`款/型/号` 太容易
     * 命中「加长款」「北区三号」「第三代」这类描述，不能当品牌证据。末尾的二/三段位数
     * 先剥掉再判断，避免把「爱他美卓萃二」里的「二」当成名字的一部分。
     */
    private fun hasBrandProperNoun(text: String): Boolean =
        PROPER_NOUN.findAll(text).any { match ->
            val name = match.groupValues[1].trimEnd('一', '二', '三', '四', '五', '六', '七', '八', '九', '十')
            name.length >= 3 && name.none { it in PROPER_NOUN_STOP }
        }

    private val index: List<Pair<MemoryProperty, String>> =
        terms.flatMap { (property, words) -> words.map { property to it.lowercase(Locale.ROOT) } }

    /**
     * 「答案必然是一个数值」的属性。
     *
     * 价格、数量、型号、功率、容量、速度、尺寸、重量、消耗量：记忆里连一个数都没写，就不可能是答案。
     * 这类属性不吃「标题命中即保留」的豁免，否则「洗衣机的型号是多少」会被一篇只讲排水的笔记顶上来；
     * 地址、来源、具体对象这类文字属性仍然保留豁免——标题讲的就是那个主题时，
     * 模型可以据此回答「记得这件事，但没记过地址」。
     */
    val NUMERIC_VALUE_PROPERTIES: Set<MemoryProperty> = setOf(
        MemoryProperty.PRICE,
        MemoryProperty.QUANTITY,
        MemoryProperty.MODEL,
        MemoryProperty.POWER,
        MemoryProperty.CAPACITY,
        MemoryProperty.SPEED,
        MemoryProperty.DIMENSION,
        MemoryProperty.WEIGHT,
        MemoryProperty.CONSUMPTION,
        MemoryProperty.RETURN,
        MemoryProperty.SUM_INSURED,
        MemoryProperty.ID_NUMBER,
        MemoryProperty.REMAINING,
    )

    /**
     * 连「标题命中」也不放行的属性。
     *
     * [NUMERIC_VALUE_PROPERTIES] 之外再加品牌：答案必然是一个专名，而个人记忆里写品牌的方式
     * 极其固定（正文里真的出现那个牌子）。标题只说「路由器」并不能回答「什么牌子」，
     * 拿标题做豁免等于把「记得这台路由器」当成「记得它的品牌」。
     */
    val STRICT_PROOF_PROPERTIES: Set<MemoryProperty> = NUMERIC_VALUE_PROPERTIES + MemoryProperty.BRAND

    /** 查询里出现的属性；同一类属性只记一次。 */
    fun of(normalizedQuery: String): Set<MemoryProperty> {
        if (normalizedQuery.isEmpty()) return emptySet()
        val out = LinkedHashSet<MemoryProperty>()
        for ((property, term) in index) {
            if (normalizedQuery.containsRecallLexeme(term)) out += property
        }
        // 「哪个牌子」同时命中 BRAND 与 ENTITY，但答案只可能是一个专名：品牌证据成立即已
        // 回答了「具体对象」，再单独要求 ENTITY 会让同一句话判两次、把答得上的记忆丢掉。
        if (MemoryProperty.BRAND in out) out.remove(MemoryProperty.ENTITY)
        return out
    }

    /** 这条记忆里有没有该类属性的任何说法。 */
    fun evidenced(file: MemoryFile, property: MemoryProperty): Boolean {
        val text = (file.headingText + " " + file.recallBody).lowercase(Locale.ROOT)
        if (terms[property].orEmpty().any { text.containsRecallLexeme(it) }) return true
        if (property == MemoryProperty.BRAND && hasBrandProperNoun(text)) return true
        // 「哪家店」问的也是具体实体，专名形态同样是证据（爱他美卓萃这种写法没有「店」字）。
        if (property == MemoryProperty.ENTITY && hasBrandProperNoun(text)) return true
        return valuePatterns[property]?.containsMatchIn(text) == true
    }

    /** 查询问了、但这条记忆完全没提的属性。 */
    /** 查询词是不是「问属性」的词本身（价格/牌子/型号…），主体锚点要把它们排除。 */
    fun isPropertyTerm(term: String): Boolean {
        val lower = term.lowercase()
        return terms.values.any { list -> list.any { it.lowercase() == lower } } ||
            terms.values.any { list -> list.any { it.length >= 2 && (it.contains(term) || term.contains(it)) } }
    }

    fun missing(
        file: MemoryFile,
        query: RecallQuery,
    ): List<MemoryProperty> {
        if (query.properties.isEmpty()) return emptyList()
        return query.properties.filterNot { evidenced(file, it) }
    }
}

/**
 * 用户点名的**具体对象**：导出格式（PDF / Markdown / JSON）与同步渠道（微信 / WebDAV / S3）。
 *
 * 这类词不是「属性类别」而是「专名」：问「支持导出 PDF 吗」时，只讲 Markdown 的笔记并没有
 * 答上问题，标题再像也不行。判定方式因此比属性更硬——记忆的标题、别名、正文里必须真的出现
 * 这个对象，出现同义词才算提过。
 */
internal object MemoryQueryTargets {
    private val targets: List<String> = listOf(
        "pdf", "word", "docx", "excel", "xlsx", "csv", "markdown", "json", "html", "纯文本",
        "微信", "钉钉", "telegram", "webdav", "s3", "坚果云", "阿里云盘", "百度网盘", "onedrive", "dropbox",
    )

    /** 同一个对象的常见别名：记忆写 `docx` 也算回答了「Word」。 */
    private val aliases: Map<String, Set<String>> = mapOf(
        "word" to setOf("word", "docx"),
        "docx" to setOf("word", "docx"),
        "excel" to setOf("excel", "xlsx"),
        "xlsx" to setOf("excel", "xlsx"),
        "markdown" to setOf("markdown", "md"),
    )

    fun of(normalizedQuery: String): Set<String> =
        targets.filterTo(LinkedHashSet()) { normalizedQuery.containsRecallLexeme(it) }

    fun evidenced(file: MemoryFile, target: String): Boolean {
        val text = listOf(file.title, file.description, file.aliases.joinToString(" "), file.recallBody)
            .joinToString(" ")
            .lowercase(Locale.ROOT)
        return aliases[target].orEmpty().plus(target).any { text.containsRecallLexeme(it) }
    }

    fun missing(file: MemoryFile, query: RecallQuery): List<String> {
        if (query.targets.isEmpty()) return emptyList()
        return query.targets.filterNot { evidenced(file, it) }
    }
}
