package me.rerere.rikkahub.data.ai.memory

/**
 * 类别冲突：查询点名了某一类里的 A，而这条记忆写的是同一类里的 B。
 *
 * 与属性缺口（[MemoryQueryProperties]）是两件不同的事：属性缺口是「记忆没记这个属性」，
 * 类别冲突是「记忆记了同类下的另一个东西」。词面召回对后者几乎无解——「车险」和「重疾险」
 * 共享「险」字，「保额」两个字在两边都出现，任何基于重合度的打分都会把重疾险笔记排在前面，
 * 而它连险种都不对，答出来的保费/保额全是错的。
 *
 * 判定故意做得很窄：**必须查询里有 A、记忆里有 B、且记忆里没有 A** 才判冲突。
 * 只要记忆同时提到 A（哪怕只是顺带一句），就不算冲突——那种情况下模型自己能读出差别。
 * 分组只收「互斥且不会同时属于同一个人同一条笔记」的类别，避免把「两个都买了」的正常记录判死。
 */
internal object MemoryCategoryConflict {

    /** 同一组内的说法互斥：问 A 时，只写 B 的笔记不能当答案。 */
    private val groups: List<Set<String>> = listOf(
        // 险种：车险、重疾险、医疗险、寿险、意外险各有各的保额与保费，串了就是错误答案。
        setOf("车险", "交强险", "重疾险", "医疗险", "寿险", "意外险", "年金险"),
        // 宠物粮食：猫粮与狗粮的牌子、分量、价格完全不能互换。
        setOf("猫粮", "狗粮", "兔粮", "鸟粮"),
    )

    /**
     * 返回冲突说明；null 表示不冲突。只看查询原句与这条记忆的标题+正文+别名，
     * 不考虑属性、不猜答案，命中即由调用方丢弃这条记忆。
     */
    fun conflictReason(normalizedQuery: String, memoryText: String): String? {
        if (normalizedQuery.isEmpty() || memoryText.isEmpty()) return null
        for (group in groups) {
            val asked = group.filter { normalizedQuery.containsRecallLexeme(it) }
            if (asked.isEmpty()) continue
            val written = group.filter { memoryText.containsRecallLexeme(it) }
            if (written.isEmpty()) continue
            // 记忆里也写了被问的那一类，就不算冲突（例如「车险和重疾险都买了」）。
            if (written.any { it in asked }) continue
            return "类别冲突：问的是${asked.joinToString("、")}，记忆写的是${written.joinToString("、")}"
        }
        return null
    }
}
