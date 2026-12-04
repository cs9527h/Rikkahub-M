package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.model.MemoryFile
import java.util.Locale

/**
 * RM-033：查询在问「哪一类属性」。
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
    BRAND("品牌/机构"),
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
     * 「升级/迁移」这类在别的话题里也常用的说法不收；「多长」同样不收——
     * 「等待期有多长」问的是时长，拿去当尺寸会把正确记忆误杀。
     */
    private val terms: Map<MemoryProperty, List<String>> = mapOf(
        MemoryProperty.PRICE to listOf(
            "价格", "价钱", "票价", "费用", "收费", "成本", "预算", "房租", "租金",
            "多少钱", "贵不贵", "price", "cost", "fare", "fee", "budget", "rent",
        ),
        MemoryProperty.BRAND to listOf(
            "品牌", "牌子", "厂商", "厂家", "哪家", "哪个牌子", "brand", "manufacturer",
            "银行", "公司", "店铺", "门店", "平台",
        ),
        MemoryProperty.COPYRIGHT to listOf("版权", "著作权", "授权方", "copyright"),
        MemoryProperty.POWER to listOf("功率", "瓦数", "多少瓦", "watt", "power"),
        MemoryProperty.CAPACITY to listOf("容量", "多少升", "装多少", "capacity"),
        MemoryProperty.SPEED to listOf("风速", "时速", "转速", "速度", "speed"),
        MemoryProperty.DIMENSION to listOf("尺寸", "直径", "长宽", "多宽", "多高", "size", "diameter"),
        MemoryProperty.WEIGHT to listOf("重量", "多重", "克重", "weight"),
        MemoryProperty.MODEL to listOf("型号", "规格", "model"),
        MemoryProperty.CONTACT to listOf("电话", "手机号", "联系方式", "邮箱", "phone", "email"),
        MemoryProperty.ADDRESS to listOf("地址", "门牌", "address"),
        MemoryProperty.DEADLINE to listOf("截止", "期限", "到期", "deadline"),
        MemoryProperty.AUTHOR to listOf("作者", "谁写", "谁画", "author"),
        MemoryProperty.SOURCE to listOf("来源", "出处", "source"),
        MemoryProperty.COLOR to listOf("颜色", "色号", "强调色", "配色", "色板", "color", "theme color"),
        MemoryProperty.QUANTITY to listOf("数量", "多少个", "几瓶", "几盒", "quantity"),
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
        MemoryProperty.PRICE to Regex("""(?:¥|￥|\d+(?:\.\d+)?\s*(?:元|块|角|美元|欧元|日元|港币))|免费|打折|折扣"""),
        MemoryProperty.POWER to Regex("""\d+(?:\.\d+)?\s*(?:w|瓦)""", RegexOption.IGNORE_CASE),
        MemoryProperty.CAPACITY to Regex("""\d+(?:\.\d+)?\s*(?:l|ml|升|毫升)""", RegexOption.IGNORE_CASE),
        MemoryProperty.SPEED to Regex("""\d+(?:\.\d+)?\s*(?:m/s|km/h|节|转/分)""", RegexOption.IGNORE_CASE),
        MemoryProperty.DIMENSION to Regex("""\d+(?:\.\d+)?\s*(?:mm|cm|寸|英寸)""", RegexOption.IGNORE_CASE),
        MemoryProperty.WEIGHT to Regex("""\d+(?:\.\d+)?\s*(?:kg|g|克|千克|斤)""", RegexOption.IGNORE_CASE),
        MemoryProperty.QUANTITY to Regex("""\d+\s*(?:个|只|瓶|盒|件|张|份)"""),
        MemoryProperty.CONTACT to Regex("""[\w.+-]+@[\w-]+\.[\w.-]+"""),
    )

    private val index: List<Pair<MemoryProperty, String>> =
        terms.flatMap { (property, words) -> words.map { property to it.lowercase(Locale.ROOT) } }

    /**
     * 有些属性不一定以「规格」「重量」这类词出现，而是直接写成数值：
     * 灯泡的 E27、电池的 5000mAh、箱子的 20 寸。这里按形状补一层证据，避免误杀。
     */
    /** 只靠「形状」而不是「数值+单位」判定的非数值属性。 */
    private val shapeEvidenceOnly = setOf(
        MemoryProperty.MODEL,
        MemoryProperty.COLOR,
        MemoryProperty.ADDRESS,
    )

    private val evidencePatterns: Map<MemoryProperty, Regex> = mapOf(
        MemoryProperty.MODEL to Regex("[a-z]{1,6}[-_]?[0-9]{1,4}|型号|规格|e27|a19"),
        MemoryProperty.DIMENSION to Regex("[0-9]+\\s*(寸|厘米|毫米|cm|mm|米)"),
        MemoryProperty.WEIGHT to Regex("[0-9]+\\s*(克|千克|公斤|斤|kg|g)"),
        MemoryProperty.POWER to Regex("[0-9]+\\s*(瓦|w|kw|千瓦)"),
        MemoryProperty.CAPACITY to Regex("[0-9]+\\s*(升|l|ml|毫升|毫安|mah)"),
        MemoryProperty.SPEED to Regex("[0-9]+\\s*(公里|千米|km|码|小时)"),
        MemoryProperty.PRICE to Regex("[¥￥]|[0-9]+\\s*(元|块|角|钱)|价格|价钱|费用|票价|收费|成本|预算|房租|租金"),
        MemoryProperty.CONTACT to Regex("电话|手机|联系方式|邮箱|email|phone|@|[0-9]{7,}"),
        MemoryProperty.ADDRESS to Regex("省|市|区|县|镇|街道|路|街|号|层|楼|地址|门牌|github|https?://|镜像|下载源|服务器|域名"),
        MemoryProperty.COLOR to Regex("颜色|色号|红色|蓝色|绿色|白色|黑色|灰色|黄色|紫色|深色|浅色|color|theme|[黄红蓝绿白黑灰紫橙粉](?:袋|箱|桶|标签|线|帽|衣服|色)"),
    )

    /** 查询里出现的属性；同一类属性只记一次。 */
    fun of(normalizedQuery: String): Set<MemoryProperty> {
        if (normalizedQuery.isEmpty()) return emptySet()
        val out = LinkedHashSet<MemoryProperty>()
        for ((property, term) in index) {
            if (normalizedQuery.containsRecallLexeme(term)) out += property
        }
        return out
    }

    /** 这条记忆里有没有该类属性的任何说法。 */
    fun evidenced(file: MemoryFile, property: MemoryProperty): Boolean {
        val text = (file.headingText + " " + file.recallBody).lowercase(Locale.ROOT)
        if (terms[property].orEmpty().any { text.containsRecallLexeme(it) }) return true
        if (valuePatterns[property]?.containsMatchIn(text) == true) return true
        // 形状证据只用来补「单位明确的取值形态」覆盖不到的非数值属性（型号 E27、20 寸、地址/镜像）。
        // 数值类属性仍走 [valuePatterns]：把它放宽会让「问了价格/容量但记忆只提到这个词」
        // 也算答上，无答案探针会被重新召回。
        if (property in shapeEvidenceOnly) return evidencePatterns[property]?.containsMatchIn(text) == true
        return false
    }

    /** 查询问了、但这条记忆完全没提的属性。 */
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
