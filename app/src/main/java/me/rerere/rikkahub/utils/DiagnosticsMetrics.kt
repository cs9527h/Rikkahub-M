package me.rerere.rikkahub.utils

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneOffset

/**
 * #638 的指标白名单与有界聚合器。
 *
 * 设计约束（与 telemetry-server 的校验逐条对应）：
 * - 指标 id 只能是 [MetricId] 里的枚举，客户端根本构造不出自由文本指标；
 * - 每条指标只保留 12 个固定耗时桶 + 计数/总和/最大值，内存上限固定（约 2KB/指标）；
 * - 进程内聚合，不落盘队列，进程被杀就丢——宁可少数据，也不在磁盘上留历史；
 * - 上报体不含 install_id、机型、语言、时区、屏幕、存储、IP；设备只用档位 + ABI 两个粗粒度维度。
 *
 * 口径：`p50`/`p95` 是分桶上界的近似值（桶边界 0/25/50/100/200/400/800/1600/3200/6400/12800ms），
 * 纯计数类指标（tokens_*、*_count、*_hit 等）只上报 `count`/`sum`，`p50`/`p95` 固定为 0。
 */
object DiagnosticsMetrics {
    const val SCHEMA = "rm-diag-1"

    private val BUCKET_UPPER_MS = longArrayOf(0, 25, 50, 100, 200, 400, 800, 1600, 3200, 6400, 12800, Long.MAX_VALUE)

    /** 只允许这些 id 出现在 payload 里；服务端有同一份列表，多一个都会被 400。 */
    enum class MetricId(val wire: String, val latency: Boolean) {
        STARTUP_COLD_MS("startup_cold_ms", true),
        STARTUP_WARM_MS("startup_warm_ms", true),
        STARTUP_FIRST_FRAME_MS("startup_first_frame_ms", true),
        FRAME_TIME_MS("frame_time_ms", true),
        JANK_COUNT("jank_count", false),
        ANR_COUNT("anr_count", false),
        CRASH_COUNT("crash_count", false),
        HEAP_JAVA_KB("heap_java_kb", false),
        HEAP_NATIVE_KB("heap_native_kb", false),
        PSS_KB("pss_kb", false),
        BG_WAKEUP_COUNT("bg_wakeup_count", false),
        CPU_TIME_MS("cpu_time_ms", false),
        API_FIRST_TOKEN_MS("api_first_token_ms", true),
        API_GEN_SPEED_TPS("api_gen_speed_tps", false),
        API_TIMEOUT_COUNT("api_timeout_count", false),
        API_ERROR_COUNT("api_error_count", false),
        TOKENS_INPUT("tokens_input", false),
        TOKENS_OUTPUT("tokens_output", false),
        TOKENS_CACHE_READ("tokens_cache_read", false),
        TOKENS_CACHE_WRITE("tokens_cache_write", false),
        MEMORY_RECALL_MS("memory_recall_ms", true),
        MEMORY_RECALL_CANDIDATES("memory_recall_candidates", false),
        MEMORY_RECALL_INJECTED_TOKENS("memory_recall_injected_tokens", false),
        MEMORY_CACHE_HIT("memory_cache_hit", false),
        MEMORY_CACHE_MISS("memory_cache_miss", false),
        CHAT_MESSAGES_BUCKET("chat_messages_bucket", false),
        CHAT_PAGE_LOAD_MS("chat_page_load_ms", true),
        MARKDOWN_RENDER_MS("markdown_render_ms", true),
        IMAGE_DECODE_MS("image_decode_ms", true),
        DB_QUERY_MS("db_query_ms", true),
        DB_MIGRATION_MS("db_migration_ms", true),
        BACKUP_MS("backup_ms", true),
        RESTORE_MS("restore_ms", true),
        TOOL_EXEC_SUCCESS("tool_exec_success", false),
        TOOL_EXEC_FAILURE("tool_exec_failure", false),
        FEATURE_USE_COUNT("feature_use_count", false),
        UPDATE_INSTALL_RESULT("update_install_result", false),
    }

    /** 固定错误码：异常原文永远不上传，只映射到这组 code。 */
    enum class ErrorCode(val wire: String) {
        API_TIMEOUT("api_timeout"),
        API_RATE_LIMITED("api_rate_limited"),
        API_AUTH("api_auth"),
        API_NETWORK("api_network"),
        API_SERVER("api_server"),
        API_BAD_RESPONSE("api_bad_response"),
        DB_ERROR("db_error"),
        DB_MIGRATION_FAILED("db_migration_failed"),
        OOM("oom"),
        ANR("anr"),
        CRASH_JAVA("crash_java"),
        CRASH_NATIVE("crash_native"),
        TOOL_ERROR("tool_error"),
        MCP_ERROR("mcp_error"),
        SKILL_ERROR("skill_error"),
        BACKUP_ERROR("backup_error"),
        RESTORE_ERROR("restore_error"),
        UPDATE_DOWNLOAD_ERROR("update_download_error"),
        UPDATE_INSTALL_ERROR("update_install_error"),
        UNKNOWN_CLASSIFIED("unknown_classified"),
    }

    private class Bins {
        val buckets = LongArray(BUCKET_UPPER_MS.size)
        var count = 0L
        var sum = 0L
        var max = 0L

        fun copy(): Bins {
            val clone = Bins()
            buckets.copyInto(clone.buckets)
            clone.count = count
            clone.sum = sum
            clone.max = max
            return clone
        }

        /** 把一份已上报但失败的快照并回来：桶、计数、总和、最大值都要加回去。 */
        fun mergeFrom(other: Bins) {
            for (i in buckets.indices) buckets[i] += other.buckets[i]
            count += other.count
            sum += other.sum
            if (other.max > max) max = other.max
        }
    }

    // The same monitor protects writes and the consent transition that discards pending data.
    // var 而非 val：drain() 要把「已取走的一批」和「上传期间新写入的一批」分开，
    // 成功只提交前者，失败再并回来，绝不因为一次网络请求丢掉采样。
    private var bins = mutableMapOf<MetricId, Bins>()
    private var errorCounts = mutableMapOf<ErrorCode, Long>()
    private var inflightBins: Map<MetricId, Bins>? = null
    private var inflightErrors: Map<ErrorCode, Long>? = null

    private var sampledTick = 0

    // 热路径（每帧/每次渲染）要先读它再决定是否计时，所以单独 volatile，读不加锁
    @Volatile
    private var collectionEnabled = false

    /** 只读视图：渲染/帧回调这类高频路径在计时之前先查它，关闭时连时钟都不读。 */
    fun isCollecting(): Boolean = collectionEnabled

    @Synchronized
    internal fun setCollectionEnabled(enabled: Boolean) {
        collectionEnabled = enabled
        if (!enabled) clear()
    }

    /** 记录一次耗时。调用方保证已在后台/非主线程高频路径做了采样。 */
    @Synchronized
    fun record(id: MetricId, valueMs: Long) {
        if (!collectionEnabled || valueMs < 0) return
        val clamped = valueMs.coerceAtMost(86_400_000L)
        val bin = bins.getOrPut(id) { Bins() }
        bin.buckets[indexOf(clamped)] += 1
        bin.count += 1
        bin.sum += clamped
        if (clamped > bin.max) bin.max = clamped
    }

    /** 计数类指标：tokens、命中次数、工具成功/失败等。 */
    @Synchronized
    fun increment(id: MetricId, by: Long = 1) {
        if (!collectionEnabled || by <= 0) return
        val bin = bins.getOrPut(id) { Bins() }
        bin.count += by
        bin.sum += by
    }

    /** 高基频指标（帧耗时）降采样：每 [every] 次只记一次，避免统计本身抢 CPU。 */
    @Synchronized
    fun recordSampled(id: MetricId, valueMs: Long, every: Int = 60) {
        if (!collectionEnabled) return
        if (every <= 1) {
            record(id, valueMs)
            return
        }
        val tick = (sampledTick + 1).also { sampledTick = it }
        if (tick % every != 0) return
        record(id, valueMs)
    }

    @Synchronized
    fun recordError(code: ErrorCode, by: Long = 1) {
        if (!collectionEnabled || by <= 0) return
        errorCounts.merge(code, by, Long::plus)
    }

    @Synchronized
    fun hasData(): Boolean =
        bins.isNotEmpty() || errorCounts.isNotEmpty() || inflightBins?.isNotEmpty() == true

    @Synchronized
    fun clear() {
        bins.clear()
        errorCounts.clear()
        inflightBins = null
        inflightErrors = null
        sampledTick = 0
    }

    /**
     * 上报契约上限，与服务端 `telemetry-server/app/diagnostics.py` 逐条对齐。
     *
     * 旧实现把所有指标一律夹到 `100_000` / `86_400_000`（按「样本数 / 毫秒」设计），
     * 而 `tokens_*` 的 `count` 是当天 token 总量、`pss_kb` 的 `sum` 是多次 KB 采样之和：
     * 一天正常用量就会被截断，报表里的 token 与内存数字直接失真（RM-821 复核）。
     *
     * 现在的做法是**不截断正常数据**：超过单条上限时把同一指标拆成多条同 id 的条目
     * （服务端按 id 求和，聚合口径不变），既不丢量也不触发整批 400。
     */
    internal const val MAX_WIRE_COUNT = 100_000L
    internal const val MAX_WIRE_COUNT_TOTAL = 10_000_000L
    internal const val MAX_WIRE_SUM = 1_000_000_000L
    internal const val MAX_WIRE_MS = 86_400_000L
    private const val MAX_WIRE_METRICS = 40

    /** 只读快照：不清空聚合器，给测试与调试用。 */
    @Synchronized
    fun snapshot(
        appVersion: String,
        sdkMajor: Int,
        abi: String,
        deviceTier: Int,
        day: String = utcDay(),
    ): JSONObject = buildPayload(bins, errorCounts, appVersion, sdkMajor, abi, deviceTier, day)

    /**
     * 取走一批：把当前聚合器原子地换成空桶，取走的那份记为 inflight。
     *
     * 上传期间新产生的采样写进新的桶，不会受影响：
     * - 上传成功 → [commitDrain] 丢掉 inflight，新采样留到下一批；
     * - 上传失败 → [rollbackDrain] 把 inflight 并回来，一条都不丢。
     *
     * 旧实现是「上传成功后 clear()」，会把请求期间新攒的样本一起清掉，属于静默丢数据。
     */
    @Synchronized
    fun drain(
        appVersion: String,
        sdkMajor: Int,
        abi: String,
        deviceTier: Int,
        day: String = utcDay(),
    ): JSONObject {
        // 正常情况下 mutex 保证没有未决 inflight；万一上次在发请求前后异常退出，
        // 这里先把它并回来再取新的一批，宁可重发也不丢。
        if (inflightBins != null) rollbackDrain()
        val takenBins = bins.mapValues { it.value.copy() }
        val takenErrors = errorCounts.toMap()
        inflightBins = takenBins
        inflightErrors = takenErrors
        bins = mutableMapOf()
        errorCounts = mutableMapOf()
        return buildPayload(takenBins, takenErrors, appVersion, sdkMajor, abi, deviceTier, day)
    }

    /** 上传成功：丢弃 inflight，只保留上传期间新产生的采样。 */
    @Synchronized
    fun commitDrain() {
        inflightBins = null
        inflightErrors = null
    }

    /** 上传失败：把 inflight 原样并回聚合器，下一次上传继续带。 */
    @Synchronized
    fun rollbackDrain() {
        val taken = inflightBins ?: return
        for ((id, bin) in taken) {
            bins.getOrPut(id) { Bins() }.mergeFrom(bin)
        }
        inflightErrors?.forEach { (code, count) -> errorCounts.merge(code, count, Long::plus) }
        inflightBins = null
        inflightErrors = null
    }

    private fun buildPayload(
        sourceBins: Map<MetricId, Bins>,
        sourceErrors: Map<ErrorCode, Long>,
        appVersion: String,
        sdkMajor: Int,
        abi: String,
        deviceTier: Int,
        day: String,
    ): JSONObject {
        val metrics = JSONArray()
        // 固定枚举顺序，便于服务端/报表做逐版本对齐
        val prepared = ArrayList<List<MetricSummary>>()
        var entries = 0
        for (id in MetricId.entries) {
            val bin = sourceBins[id] ?: continue
            if (bin.count == 0L) continue
            val summaries = MetricSummary(
                id = id,
                count = bin.count,
                sum = bin.sum,
                p50 = id.percentile(bin, 0.50),
                p95 = id.percentile(bin, 0.95),
                max = bin.max,
            ).normalized().withinContract()
            prepared += summaries
            entries += summaries.size
        }
        // 服务端一条 payload 最多 40 条指标；真遇到几乎所有指标都要拆的极端情况，
        // 退回「每条指标一条」的单条形态，宁可少量截断也不能整批被拒。
        val finalList = if (entries > MAX_WIRE_METRICS) prepared.map { list -> listOf(list.first().clippedSingle()) } else prepared
        for (summaries in finalList) {
            for (summary in summaries) {
                metrics.put(
                    JSONObject()
                        .put("id", summary.id.wire)
                        .put("count", summary.count)
                        .put("sum", summary.sum)
                        .put("p50", summary.p50)
                        .put("p95", summary.p95)
                        .put("max", summary.max),
                )
            }
        }

        val errors = JSONArray()
        for (code in ErrorCode.entries) {
            val count = sourceErrors[code] ?: continue
            errors.put(JSONObject().put("code", code.wire).put("count", count.coerceAtMost(MAX_WIRE_COUNT_TOTAL)))
        }

        return JSONObject()
            .put("schema", SCHEMA)
            .put("app_version", appVersion.take(20))
            .put("sdk_major", sdkMajor)
            .put("abi", abi.lowercase().takeIf { it in ABI_WHITELIST } ?: "unknown")
            .put("device_tier", deviceTier.coerceIn(0, 3))
            .put("window_start", day)
            .put("window_end", day)
            .put("metrics", metrics)
            .put("errors", errors)
    }

    private data class MetricSummary(
        val id: MetricId,
        val count: Long,
        val sum: Long,
        val p50: Long,
        val p95: Long,
        val max: Long,
    ) {
        /**
         * 裁剪之后重建协议不变量 `p50 <= p95 <= max` 与 `p95 <= sum`。
         *
         * 单独夹 `max`/`sum` 会打破原本成立的顺序（max 被夹小、p95 还停在旧值），
         * 而服务端对顺序和 `p95 > sum` 都是整批拒绝，所以顺序要在裁剪之后再立一次。
         */
        fun normalized(): MetricSummary {
            val cappedMax = max.coerceIn(0L, MAX_WIRE_MS)
            val cappedP95 = p95.coerceIn(0L, cappedMax)
            val cappedP50 = p50.coerceIn(0L, cappedP95)
            return copy(
                sum = sum.coerceAtLeast(cappedP95),
                p50 = cappedP50,
                p95 = cappedP95,
                max = cappedMax,
            )
        }

        /** 极端情况下退回单条形态：按上限夹一次，保证协议合法。 */
        fun clippedSingle(): MetricSummary {
            val countCap = if (id.latency) MAX_WIRE_COUNT else MAX_WIRE_COUNT_TOTAL
            return copy(count = count.coerceAtMost(countCap), sum = sum.coerceAtMost(MAX_WIRE_SUM))
        }

        /**
         * 超过单条上限时拆成多条同 id 条目，而不是把正常数据截断。
         *
         * 服务端按 id 汇总（`_metric_block` 对同 id 的 count 求和），所以拆条不改变总量；
         * 每份都保留原来的 p50/p95/max，只按比例分 count/sum，分位数口径也随之按 count 加权。
         */
        fun withinContract(): List<MetricSummary> {
            val countCap = if (id.latency) MAX_WIRE_COUNT else MAX_WIRE_COUNT_TOTAL
            val byCount = (count + countCap - 1) / countCap
            val bySum = (sum + MAX_WIRE_SUM - 1) / MAX_WIRE_SUM
            // p95 是每份都必须满足的下界：sum 不够切这么多份时就少切，绝不让某份 sum < p95
            val maxBySum = if (p95 > 0L) maxOf(1L, sum / p95) else Long.MAX_VALUE
            val parts = maxOf(1L, maxOf(byCount, bySum))
                .coerceAtMost(minOf(maxOf(1L, count), maxBySum))
                .toInt()
            if (parts <= 1) return listOf(clippedSingle())

            val out = ArrayList<MetricSummary>(parts)
            var leftCount = count
            var leftSum = sum
            for (index in 0 until parts) {
                val remaining = parts - index
                val partCount = if (index == parts - 1) {
                    leftCount
                } else {
                    minOf(countCap, leftCount - (remaining - 1)).coerceAtLeast(1L)
                }
                val partSum = if (index == parts - 1) {
                    leftSum
                } else {
                    // 按剩余份数均分，同时保证每份不低于 p95（协议要求 p95 <= sum）
                    minOf(MAX_WIRE_SUM, maxOf(p95, leftSum / remaining))
                }
                out += copy(count = partCount, sum = partSum)
                leftCount -= partCount
                leftSum -= partSum
            }
            return out
        }
    }

    private fun MetricId.percentile(bin: Bins, q: Double): Long {
        if (!latency || bin.count == 0L) return 0
        val target = (bin.count * q).toLong().coerceAtLeast(1)
        var seen = 0L
        for (i in bin.buckets.indices) {
            seen += bin.buckets[i]
            if (seen >= target) {
                // 分桶上界可能超过实际最大值（例如只有 2000ms 样本却落在 3200ms 桶），
                // 协议要求 p50 ≤ p95 ≤ max，这里夹到 max，宁可保守也不越界。
                val edge = BUCKET_UPPER_MS[i]
                return if (edge == Long.MAX_VALUE) bin.max else minOf(edge, bin.max)
            }
        }
        return bin.max
    }

    private fun indexOf(value: Long): Int {
        for (i in 0 until BUCKET_UPPER_MS.size - 1) {
            if (value <= BUCKET_UPPER_MS[i]) return i
        }
        return BUCKET_UPPER_MS.size - 1
    }

    private val ABI_WHITELIST = setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64", "unknown")

    fun utcDay(epochMillis: Long = System.currentTimeMillis()): String =
        Instant.ofEpochMilli(epochMillis).atZone(ZoneOffset.UTC).toLocalDate().toString()

    /** 设备档位只做 0..3 四档，避免机型 + 参数组合成指纹。 */
    fun deviceTier(context: Context): Int = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        when {
            am.isLowRamDevice -> 0
            am.memoryClass <= 128 -> 1
            am.memoryClass <= 256 -> 2
            else -> 3
        }
    }.getOrDefault(3)

    fun primaryAbi(): String = runCatching {
        Build.SUPPORTED_ABIS.firstOrNull()?.lowercase() ?: "unknown"
    }.getOrDefault("unknown")
}
