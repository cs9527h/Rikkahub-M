package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.model.MemoryFile
import java.util.Locale

/**
 * RM-033：问题在问哪一类「属性」。
 *
 * 纯词面召回的结构性缺陷是：记忆里有实体（渡船、自行车、灭火毯），字面高度相似，但问题问的是
 * 价格 / 品牌 / 负责人，记忆里没有这个属性。此时召回一条「很像」的记忆比不召回更糟——模型会拿
 * 一段不含答案的正文去组织答案。
 *
 * 这里只做**高精度**的属性识别，识别不出来就不拦截：宁可漏拦，也不要把真的能回答的记忆挡掉。
 * 时间、地点、数量这类属性在中文里有太多写法（「周二领取」「后甲板」「两晚」），字面证据不可靠，
 * 因此不纳入本轮门禁。
 */
internal enum class RecallAttribute(val label: String) {
    PRICE("价格"),
    BRAND("品牌或型号"),
    CONTACT("联系方式"),
    PERSON("负责人"),
}

internal object MemoryRecallAttributes {
    /** 识别用词：问句里出现这些说法，说明用户在问对应属性。 */
    private val cues: Map<RecallAttribute, List<String>> = mapOf(
        RecallAttribute.PRICE to listOf(
            "多少钱", "价格", "价钱", "收费", "费用", "票价", "售价", "贵不贵", "几块钱", "预算",
        ),
        RecallAttribute.BRAND to listOf(
            "什么牌子",
            "哪个牌子",
            "什么品牌",
            "哪个品牌",
            "品牌",
            "牌子",
            "型号",
            "哪款",
        ),
        RecallAttribute.CONTACT to listOf(
            "电话",
            "手机号",
            "联系方式",
            "邮箱",
            "客服",
        ),
        RecallAttribute.PERSON to listOf(
            "哪位",
            "负责人",
            "联系人",
            "作者",
            "版权",
        ),
    )

    /** 证据用词：记忆正文里要能看出这个属性确实有值。 */
    private val evidence: Map<RecallAttribute, List<String>> = mapOf(
        RecallAttribute.PRICE to listOf(
            "价格", "价钱", "收费", "费用", "票价", "售价", "免费", "折扣", "¥", "￥", "美元",
        ),
        RecallAttribute.BRAND to listOf("品牌", "牌子", "型号", "厂商", "出品"),
        RecallAttribute.CONTACT to listOf("电话", "手机", "邮箱", "联系", "客服", "微信", "QQ"),
        RecallAttribute.PERSON to listOf(
            "负责人", "联系人", "作者", "保管", "领队", "老师", "店长", "值班", "版权", "经理",
        ),
    )

    /** 金额证据：数字 + 元/块，避免把「元素」「方块」误当成价格。 */
    private val moneyAmount = Regex("""\d+(?:\.\d+)?\s*(?:元|块|美元|欧元|日元)""")

    /** 问句里显式问到的属性；同一句里问两件事时返回两个。 */
    fun asked(query: String): Set<RecallAttribute> {
        if (query.isBlank()) return emptySet()
        val normalized = query.lowercase(Locale.ROOT)
        val out = LinkedHashSet<RecallAttribute>()
        for ((attribute, words) in cues) {
            if (words.any { it in normalized }) out += attribute
        }
        return out
    }

    /** 这条记忆里能不能找到该类属性的值。 */
    fun evidenceFor(file: MemoryFile, attribute: RecallAttribute): Boolean {
        val text = buildString {
            append(file.title)
            append(' ')
            append(file.description)
            append(' ')
            append(file.aliases.joinToString(" "))
            append(' ')
            append(file.recallBody)
        }.lowercase(Locale.ROOT)
        if (evidence[attribute].orEmpty().any { it in text }) return true
        return attribute == RecallAttribute.PRICE && moneyAmount.containsMatchIn(text)
    }
}

/**
 * 这条记忆**一个**被问到的属性都答不上来。
 *
 * 只要求答上其中一个，是为了保留「一句问两件事、记忆里只写了一件」的部分答案：部分答案仍然有用，
 * 完全答不上才是误召回。宽泛问题（「你还记得价格的事吗」）本来就不要求具体命中，不参与门禁。
 */
internal fun RecallQuery.answersNothing(file: MemoryFile): Boolean {
    if (broad || attributes.isEmpty()) return false
    return attributes.none { MemoryRecallAttributes.evidenceFor(file, it) }
}

/** 诊断用：这条记忆缺了哪些被问到的属性。 */
internal fun RecallQuery.missingAttributes(file: MemoryFile): Set<RecallAttribute> {
    if (broad || attributes.isEmpty()) return emptySet()
    return attributes.filterNot { MemoryRecallAttributes.evidenceFor(file, it) }.toSet()
}
