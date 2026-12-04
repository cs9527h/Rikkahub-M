package me.rerere.feedback

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * 使用统计 / 技术诊断的管理端读取（#638 服务端）。
 *
 * 与反馈管理共用同一枚管理员令牌，也共用同一套 `Authorization: Bearer` 依赖；
 * 客户端不保存任何服务端凭据，令牌只来自用户在开发者模式里的一次输入。
 */
class AdminTelemetryClient(
    serverBase: String,
    private val token: () -> String?,
    private val http: OkHttpClient = FeedbackClient.defaultHttp(),
) {
    private val base = serverBase.trimEnd('/')
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    suspend fun stats(days: Int = 30): TelemetryStats =
        json.decodeFromString(get("$base/admin/api/stats?days=${days.coerceIn(1, 365)}"))

    suspend fun diagnostics(from: String? = null, to: String? = null, version: String? = null): DiagnosticsReport {
        val query = buildList {
            from?.let { add("from=$it") }
            to?.let { add("to=$it") }
            version?.let { add("version=$it") }
        }.joinToString("&")
        return json.decodeFromString(get("$base/v1/diagnostics/report" + if (query.isEmpty()) "" else "?$query"))
    }

    suspend fun aggregateExport(): String = get("$base/admin/api/export")

    private suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer " + token().orEmpty())
            .get()
            .build()
        try {
            http.newCall(request).execute().use { response ->
                val body = response.body.string()
                when {
                    response.isSuccessful -> body
                    response.code == 401 ->
                        throw FeedbackException(FeedbackException.Kind.UNAUTHORIZED, "需要管理员令牌", response.code)
                    response.code == 403 ->
                        throw FeedbackException(FeedbackException.Kind.FORBIDDEN, "管理员令牌无效，或管理接口未启用", response.code)
                    else -> throw FeedbackException(
                        FeedbackException.Kind.SERVER,
                        "统计服务返回 ${response.code}",
                        response.code,
                    )
                }
            }
        } catch (error: FeedbackException) {
            throw error
        } catch (error: IOException) {
            throw FeedbackException(FeedbackException.Kind.NETWORK, "无法连接统计服务")
        }
    }
}

@Serializable
data class DiagnosticsReport(
    val range: Range = Range(),
    val samples: Int = 0,
    val versions: List<VersionBlock> = emptyList(),
    val metrics: Map<String, MetricBlock> = emptyMap(),
    val errors: List<ErrorBlock> = emptyList(),
    val comparison: Comparison? = null,
    @SerialName("suppressed_groups") val suppressedGroups: Int = 0,
    @SerialName("suppress_threshold_batches") val suppressThreshold: Int = 0,
    @SerialName("rejections") val rejections: Map<String, Int> = emptyMap(),
    val privacy: String = "",
) {
    @Serializable
    data class Range(
        @SerialName("from") val from: String = "",
        @SerialName("to") val to: String = "",
    )

    @Serializable
    data class VersionBlock(
        val version: String = "",
        val samples: Int = 0,
        @SerialName("device_tier") val deviceTier: Map<String, Int> = emptyMap(),
        val sdk: Map<String, Int> = emptyMap(),
        val abi: Map<String, Int> = emptyMap(),
    )

    @Serializable
    data class MetricBlock(
        val count: Int = 0,
        val p50: Double = 0.0,
        val p95: Double = 0.0,
        val max: Double = 0.0,
        val batches: Int = 0,
    )

    @Serializable
    data class ErrorBlock(val code: String = "", val count: Int = 0, val versions: Int = 0)

    @Serializable
    data class Comparison(
        val version: String = "",
        val baseline: String = "",
        val suppressed: Boolean = false,
        val reason: String? = null,
        val metrics: Map<String, Change> = emptyMap(),
    ) {
        @Serializable
        data class Change(
            val p50: Double = 0.0,
            @SerialName("p50_baseline") val p50Baseline: Double = 0.0,
            @SerialName("p50_change_pct") val p50ChangePct: Double? = null,
            val p95: Double = 0.0,
            @SerialName("p95_baseline") val p95Baseline: Double = 0.0,
            @SerialName("p95_change_pct") val p95ChangePct: Double? = null,
        )
    }
}
