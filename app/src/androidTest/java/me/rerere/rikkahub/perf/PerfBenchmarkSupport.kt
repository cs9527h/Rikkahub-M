package me.rerere.rikkahub.perf

import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 2.4.0 性能专项共用的仪器测试测量工具。
 *
 * 口径与既有 `RkmLongChatPerf` / `LONG_CHAT_DB_PERF` 证据入口保持一致：
 * - 所有耗时用 [System.nanoTime] 包裹真实 DAO / 组合路径；
 * - 结果同时写 logcat（发布 connected 校验脚本归档）和 stdout（androidTest XML 的 system-out）；
 * - 不在这里做宽松阈值判失败：基准只采集数字，断言在各用例里按真实行为写。
 */
internal object PerfBenchmarkSupport {
    const val TAG = "RkmLongChatPerf"
    const val MARKER = "LONG_CHAT_DB_PERF"

    fun median(samples: List<Long>): Long =
        if (samples.isEmpty()) 0L else samples.sorted()[samples.size / 2]

    fun percentile(samples: List<Long>, ratio: Double): Long {
        if (samples.isEmpty()) return 0L
        val sorted = samples.sorted()
        val index = (sorted.size * ratio).coerceIn(0.0, (sorted.size - 1).toDouble()).toInt()
        return sorted[index]
    }

    const val UI_MARKER = "LONG_CHAT_UI_PERF"

    /** 记录一条已采集好的耗时样本序列，按 µs 输出中位 / p95。 */
    fun record(
        label: String,
        samples: List<Long>,
        extra: Map<String, String> = emptyMap(),
        marker: String = MARKER,
    ) {
        val medianUs = median(samples) / 1_000.0
        val p95Us = percentile(samples, 0.95) / 1_000.0
        val suffix = extra.entries.joinToString(separator = " ") { "${it.key}=${it.value}" }
        val line = "$marker $label samples=${samples.size} medianUs=${"%.2f".format(medianUs)} " +
            "p95Us=${"%.2f".format(p95Us)} $suffix".trimEnd()
        Log.i(TAG, line)
        println(line)
    }

    /** 跑一次 EXPLAIN QUERY PLAN，返回每行 detail 文本。 */
    fun explainPlan(db: SupportSQLiteDatabase, sql: String, args: Array<Any?> = emptyArray()): List<String> {
        db.query("EXPLAIN QUERY PLAN $sql", args).use { cursor ->
            val detailIndex = cursor.getColumnIndex("detail")
            val rows = mutableListOf<String>()
            while (cursor.moveToNext()) {
                rows += if (detailIndex >= 0) cursor.getString(detailIndex) else cursor.getString(0)
            }
            return rows
        }
    }

    /**
     * 热查询是否走了索引：EQP 里对目标表必须是 SEARCH（索引/主键扫描），
     * 不能是裸 SCAN 全表；命中索引时 detail 会带 `USING INDEX` / `USING PRIMARY KEY`。
     */
    fun planSearchesTable(plan: List<String>, table: String): Boolean {
        val tableRows = plan.filter { it.contains(table, ignoreCase = true) }
        if (tableRows.isEmpty()) return false
        return tableRows.any { row ->
            row.contains("SEARCH", ignoreCase = true) &&
                (row.contains("USING INDEX", ignoreCase = true) ||
                    row.contains("USING COVERING INDEX", ignoreCase = true) ||
                    row.contains("USING PRIMARY KEY", ignoreCase = true))
        }
    }

    /** 热查询计划里不允许出现对目标表的全表 SCAN。 */
    fun planHasFullScan(plan: List<String>, table: String): Boolean =
        plan.any { it.contains("SCAN", ignoreCase = true) && it.contains(table, ignoreCase = true) }

    inline fun measure(block: () -> Unit): Long {
        val started = System.nanoTime()
        block()
        return System.nanoTime() - started
    }
}
