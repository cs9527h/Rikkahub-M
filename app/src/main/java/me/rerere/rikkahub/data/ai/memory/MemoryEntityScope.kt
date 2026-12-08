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

    fun conflictReason(query: RecallQuery, file: MemoryFile): String? {
        val text = query.normalized
        if (text.length < 4) return null
        val heading = file.headingText
        val body = file.recallBody
        val aliases = file.aliases.joinToString(" ")
        for (start in 0..text.length - 4) {
            for (modifierLength in 2..3) {
                val modifierEnd = start + modifierLength
                if (modifierEnd > text.length - 2) continue
                val modifier = text.substring(start, modifierEnd)
                // 只处理中文：英文标题里的子串重合（cart return / return）不是「同领域不同实体」，
                // 拿字符长度当词的边界会把英文查询整片误杀。
                if (!modifier.all(::isHan)) continue
                if (modifier.any { it in functionChars }) continue
                for (headLength in 2..4) {
                    val headEnd = modifierEnd + headLength
                    if (headEnd > text.length) continue
                    val head = text.substring(modifierEnd, headEnd)
                    if (!head.all(::isHan)) continue
                    if (head.any { it in functionChars }) continue
                    val headAt = heading.indexOf(head)
                    if (headAt <= 0) continue
                    if (heading.contains(modifier) || body.contains(modifier) || aliases.contains(modifier)) continue
                    return "同领域不同实体：问的是「$modifier$head」，这条讲的是「${heading.take(headAt + head.length)}」"
                }
            }
        }
        return null
    }
}
