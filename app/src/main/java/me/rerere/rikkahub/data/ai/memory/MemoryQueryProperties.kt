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
}

internal object MemoryQueryProperties {
    /**
     * 通用属性词表。只收不会跨领域误伤的词：
     * 「升级/迁移」「多大/多久」这类在别的话题里也常用的说法不收。
     */
    private val terms: Map<MemoryProperty, List<String>> = mapOf(
        MemoryProperty.PRICE to listOf("价格", "价钱", "票价", "费用", "收费", "成本", "多少钱", "贵不贵", "price", "cost", "fare", "fee"),
        MemoryProperty.BRAND to listOf("品牌", "牌子", "厂商", "厂家", "brand", "manufacturer"),
        MemoryProperty.COPYRIGHT to listOf("版权", "著作权", "授权方", "copyright"),
        MemoryProperty.POWER to listOf("功率", "瓦数", "多少瓦", "watt", "power"),
        MemoryProperty.CAPACITY to listOf("容量", "多少升", "装多少", "capacity"),
        MemoryProperty.SPEED to listOf("风速", "时速", "转速", "速度", "speed"),
        MemoryProperty.DIMENSION to listOf("尺寸", "直径", "长宽", "多长", "多宽", "多高", "size", "diameter"),
        MemoryProperty.WEIGHT to listOf("重量", "多重", "克重", "weight"),
        MemoryProperty.MODEL to listOf("型号", "规格", "model"),
        MemoryProperty.CONTACT to listOf("电话", "手机号", "联系方式", "邮箱", "phone", "email"),
        MemoryProperty.ADDRESS to listOf("地址", "门牌", "address"),
        MemoryProperty.DEADLINE to listOf("截止", "期限", "到期", "deadline"),
        MemoryProperty.AUTHOR to listOf("作者", "谁写", "谁画", "author"),
        MemoryProperty.SOURCE to listOf("来源", "出处", "source"),
        MemoryProperty.COLOR to listOf("颜色", "色号", "强调色", "配色", "色板", "color", "theme color"),
        MemoryProperty.QUANTITY to listOf("数量", "多少个", "几瓶", "几盒", "quantity"),
    )

    private val index: List<Pair<MemoryProperty, String>> =
        terms.flatMap { (property, words) -> words.map { property to it.lowercase(Locale.ROOT) } }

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
        return terms[property].orEmpty().any { text.containsRecallLexeme(it) }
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
