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
    }

    // The same monitor protects writes and the consent transition that discards pending data.
    private val bins = mutableMapOf<MetricId, Bins>()
    private val errorCounts = mutableMapOf<ErrorCode, Long>()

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
    fun hasData(): Boolean = bins.isNotEmpty() || errorCounts.isNotEmpty()

    @Synchronized
    fun clear() {
        bins.clear()
        errorCounts.clear()
        sampledTick = 0
    }

    /**
     * 上报前裁剪的硬上限，与服务端 `telemetry-server/app/diagnostics.py` 的线上契约逐条对齐。
     *
     * 聚合器在进程内一直累加（一天可能跑满几小时），`sum`/`count` 很容易越过服务端按
     * 「单个样本 / 样本条数」设计的限制：`tokens_input` 的 `count` 是 token **总量**，
     * `pss_kb` 的 `sum` 是多次 KB 采样之和，一天正常用量就会超。只要有一项越界，
     * 服务端会**整批** 400（`字段 metrics.N.count 不合法`），把所有合法指标一起丢掉，
     * 因此宁可在客户端截断，也不能让整批落空（RM-821）。
     *
     * 服务端新口径（计数类放到 1000 万 / 10 亿）部署后，这两个值可以跟着放宽。
     */
    internal const val MAX_WIRE_COUNT = 100_000L
    internal const val MAX_WIRE_SUM = 86_400_000L
    internal const val MAX_WIRE_MS = 86_400_000L

    /** 每日一批的结构化 payload：没有 install_id，没有自由文本。 */
    @Synchronized
    fun snapshot(
        appVersion: String,
        sdkMajor: Int,
        abi: String,
        deviceTier: Int,
        day: String = utcDay(),
    ): JSONObject {
        val metrics = JSONArray()
        // 固定枚举顺序，便于服务端/报表做逐版本对齐
        for (id in MetricId.entries) {
            val bin = bins[id] ?: continue
            if (bin.count == 0L) continue
            val summary = MetricSummary(
                id = id,
                count = bin.count.coerceIn(1L, MAX_WIRE_COUNT),
                sum = bin.sum.coerceIn(0L, MAX_WIRE_SUM),
                p50 = id.percentile(bin, 0.50),
                p95 = id.percentile(bin, 0.95),
                max = bin.max.coerceIn(0L, MAX_WIRE_MS),
            ).normalized()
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

        val errors = JSONArray()
        for (code in ErrorCode.entries) {
            val count = errorCounts[code] ?: continue
            errors.put(JSONObject().put("code", code.wire).put("count", count))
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
