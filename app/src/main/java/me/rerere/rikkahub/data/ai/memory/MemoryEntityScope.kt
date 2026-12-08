package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.model.MemoryFile

/**
 * 同领域不同实体：查询点名了一个带限定语的子类（「运动相机」），记忆讲的是同一个大类的
 * 另一个子类（「二手相机」）。
 *
 * 为什么不能只靠词面覆盖率：两者共享「相机」二字，覆盖率足以过阈值，但答案并不通用——
 * 运动相机的价格和二手相机的价格不是一回事。判定不查任何商品词表，只看结构：
 *
 *  1. 查询里存在紧邻的「限定语 + 中心词」（运动 | 相机）；
 *  2. 中心词出现在记忆标题里，但**不在标题开头**；
 *  3. 标题在中心词之前已经带了自己的限定语（二手），而查询的限定语在标题、正文、别名里都不存在。
 *
 * 三条同时成立才算冲突。所以问「相机多少钱」不会被「二手相机」误伤（查询没有限定语），
 * 问「二手相机多少钱」也不会（限定语与标题一致），问「车险保额」这种中心词在标题开头的更不会。
 */
internal object MemoryEntityScope {
    private val functionChars: Set<Char> = setOf(
        '的', '是', '了', '在', '有', '和', '与', '就', '都', '也', '很', '这', '那', '哪', '什', '么',
        '多', '少', '几', '吗', '呢', '吧', '啊', '我', '你', '他', '她', '它', '们', '个', '一', '不',
        '要', '会', '能', '把', '被', '给', '让', '从', '到', '对', '为', '以', '而', '但', '又', '还',
        '只', '才', '请', '帮', '问', '下', '上', '里', '中', '外', '前', '后', '时', '候',
    )

    private fun isHan(char: Char): Boolean =
        Character.UnicodeScript.of(char.code) == Character.UnicodeScript.HAN

    /** 动词/疑问词不是商品限定语：「支持导出」「怎么导出」不能被当成另一个子类。 */
    private val verbModifiers: Set<String> = setOf(
        "支持", "能否", "可以", "怎么", "如何", "是否", "需要", "想要", "怎样", "为什么",
        "哪里", "什么", "多少", "请问", "帮我", "告诉", "查看", "修改", "设置", "打开",
    )

    fun conflictReason(query: RecallQuery, file: MemoryFile): String? {
        val text = query.normalized
        if (text.length < 4) return null
        val heading = file.headingText
        val body = file.recallBody
        val aliases = file.aliases.joinToString(" ")
        // 只看查询开头的名词短语：「运动相机多少钱」是商品名开头；「召回内容放哪里不影响缓存」
        // 里的「影响 + 缓存」是动宾结构，不是另一个商品子类。收窄到开头，避免误杀整片语料。
        for (start in 0..0) {
            for (modifierLength in 2..3) {
                val modifierEnd = start + modifierLength
                if (modifierEnd > text.length - 2) continue
                val modifier = text.substring(start, modifierEnd)
                // 只处理中文：英文标题里的子串重合（cart return / return）不是「同领域不同实体」，
                // 拿字符长度当词的边界会把英文查询整片误杀。
                if (!modifier.all(::isHan)) continue
                if (modifier.any { it in functionChars }) continue
                if (modifier in verbModifiers) continue
                for (headLength in 2..4) {
                    val headEnd = modifierEnd + headLength
                    if (headEnd > text.length) continue
                    val head = text.substring(modifierEnd, headEnd)
                    if (!head.all(::isHan)) continue
                    if (head.any { it in functionChars }) continue
                    val headAt = heading.indexOf(head)
                    if (headAt <= 0) continue
                    // 标题在中心词之前的限定语必须是汉字子类名，而且查询里没出现过：
                    // 「PDF 导出」的前缀是格式名、「工程约定」的前缀就是查询里的「工程」，
                    // 两者都不是「另一个商品子类」，不能按冲突处理。
                    val prefixTail = heading.substring(0, headAt).takeLast(4).filter(::isHan)
                    if (prefixTail.length < 2) continue
                    if (text.contains(prefixTail)) continue
                    if (heading.contains(modifier) || body.contains(modifier) || aliases.contains(modifier)) continue
                    return "同领域不同实体：问的是「$modifier$head」，这条讲的是「${heading.take(headAt + head.length)}」"
                }
            }
        }
        return null
    }
}
