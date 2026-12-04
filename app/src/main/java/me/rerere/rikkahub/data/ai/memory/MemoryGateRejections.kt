package me.rerere.rikkahub.data.ai.memory

/**
 * RM-032：写库前被 [MemoryValueGate] 拦下的事实按原因计数。
 *
 * 两个自动写记忆的生产入口都会走到这里记账：
 * - 后台整理 agent 调用记忆工具（`MemoryConsolidator` → `buildMemoryTools`）；
 * - 历史提取任务（`HistoryMemoryManager.run` → `parseHistoryCandidates`）。
 *
 * 计数只是可观测性：拦截判定本身仍由 [MemoryValueGate] 负责，这里不重复判定、不联网、不碰数据库。
 * 进程内有界（原因码数量固定），线程安全；测试用 [reset] 清空隔离。
 */
object MemoryGateRejections {
    private val lock = Any()
    private val counts = LinkedHashMap<MemoryDropReason, Int>()

    /** 记录单条被丢弃的事实。 */
    fun record(reason: MemoryDropReason) {
        synchronized(lock) {
            counts[reason] = (counts[reason] ?: 0) + 1
        }
    }

    /** 批量记录一批被丢弃的判定结果，与 [MemoryGateResult.dropped] 对应。 */
    fun recordAll(dropped: List<MemoryFactVerdict>) {
        dropped.forEach { verdict -> verdict.reason?.let(::record) }
    }

    /** 当前累计的「原因 → 次数」快照。 */
    fun snapshot(): Map<MemoryDropReason, Int> = synchronized(lock) { counts.toMap() }

    /** 被拦下的事实总数。 */
    val total: Int get() = snapshot().values.sum()

    /** 某类原因被拦下的次数。 */
    fun countOf(reason: MemoryDropReason): Int = snapshot()[reason] ?: 0

    /**
     * 短文案，例如「噪声拦截 5 条：问句 2 · 寒暄 1」；一条都没丢时返回 null。
     * 只含原因类别与计数，不含任何聊天正文，贴到诊断或首页摘要里也不会泄漏用户内容。
     */
    fun summaryLabel(limit: Int = 4): String? {
        val snap = snapshot()
        if (snap.isEmpty()) return null
        val top = snap.entries.sortedByDescending { it.value }.take(limit)
        val parts = top.map { "${it.key.label} ${it.value}" }
        return "噪声拦截 ${snap.values.sum()} 条：" + parts.joinToString(" · ")
    }

    /** 测试隔离用：清空全部累计。 */
    fun reset() {
        synchronized(lock) { counts.clear() }
    }
}
