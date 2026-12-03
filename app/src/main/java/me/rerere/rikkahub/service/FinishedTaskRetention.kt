package me.rerere.rikkahub.service

/**
 * RM-006：后台命令记录的内存边界。
 *
 * 根因：`BackgroundShellManager` 的 `_tasks` / `handles` 只在「删除会话 / 删除工作区」时
 * 清理。命令结束（EXITED / KILLED）后记录连同它的句柄（进程句柄、日志读取位置）一直留在
 * 进程里；长时间运行、跑过很多命令后，这部分内存只增不减，而用户早已看不到那些行。
 *
 * 这里给出纯函数策略，便于 JVM 单测覆盖边界：
 * 1. 运行中的任务永不淘汰；
 * 2. 结束超过 [ttlMillis] 的记录直接淘汰（面板只看最近的操作）；
 * 3. 结束记录数量超过 [maxFinished] 时，从最早结束的开始淘汰。
 *
 * 淘汰的是「显示记录 + 句柄」，命令和日志文件本身的清理仍由既有的工作区清理负责。
 */
internal object FinishedTaskRetention {
    /** 每个进程保留的已结束命令记录数上限：远大于单轮里会读取的数量，同时封住增长。 */
    const val MAX_FINISHED_TASKS: Int = 64

    /** 已结束记录的最长保留时间：半小时前的结束记录不再占内存。 */
    const val FINISHED_TTL_MS: Long = 30 * 60 * 1_000L

    /** 只用于淘汰决策的最小字段集合，避免纯函数依赖 Android / 仓库类型。 */
    data class RetainedTask(
        val id: String,
        val finished: Boolean,
        val endedAt: Long?,
    )

    /** @return 需要淘汰的任务 id，运行中的任务不会出现在结果里。 */
    fun idsToPrune(
        tasks: Collection<RetainedTask>,
        now: Long,
        maxFinished: Int = MAX_FINISHED_TASKS,
        ttlMillis: Long = FINISHED_TTL_MS,
    ): List<String> {
        if (tasks.isEmpty()) return emptyList()
        val cap = if (maxFinished > 0) maxFinished else MAX_FINISHED_TASKS
        val ttl = if (ttlMillis > 0) ttlMillis else FINISHED_TTL_MS
        val finished = tasks.filter { it.finished }
        if (finished.isEmpty()) return emptyList()

        val expired = finished.filter { task ->
            val endedAt = task.endedAt ?: return@filter false
            now - endedAt > ttl
        }
        val expiredIds = expired.mapTo(mutableSetOf()) { it.id }
        val remaining = finished.filter { it.id !in expiredIds }
        // 剩下的按结束时间从早到晚排队；保留最新的 cap 条，更早的那些淘汰
        val byAge = remaining.sortedBy { it.endedAt ?: Long.MAX_VALUE }
        val overflowCount = byAge.size - cap
        if (overflowCount <= 0) return expiredIds.toList()
        return expiredIds.toList() + byAge.take(overflowCount).map { it.id }
    }
}
