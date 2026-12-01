package me.rerere.telemetry

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.min
import kotlin.random.Random

sealed interface ReportResult {
    /** 上报成功（或服务端幂等命中），今天不再尝试。 */
    data object Sent : ReportResult

    data class Retry(val reason: String, val delayMillis: Long) : ReportResult

    data class Skipped(val reason: String) : ReportResult
}

sealed interface DeleteResult {
    data object Deleted : DeleteResult

    data class Failed(val reason: String) : DeleteResult

    data object NothingToDelete : DeleteResult
}

/**
 * 上报与删除的全部决策都在这里，且不碰 Android API——所以能在 JVM 单测里跑真逻辑。
 *
 * 硬约束：
 * - 开关关闭、没有有效配置、配置里的 `enabled=false`：一个请求都不发；
 * - 每个 UTC 日最多成功一次；失败按指数退避（30s 起，上限 1h，±25% 抖动）；
 * - 任何异常都被吞掉并转成 [ReportResult]，统计永远不能影响聊天；
 * - 删除必须带凭证，服务端确认后才清本地身份。
 */
class TelemetryReporter(
    private val store: TelemetryStore,
    private val transport: TelemetryTransport,
    private val publicKeyPem: String = TELEMETRY_SIGNING_PUBLIC_KEY_PEM,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val random: Random = Random.Default,
) {
    private val json = Json { encodeDefaults = true }

    suspend fun reportIfDue(appVersion: String, sdkMajor: Int): ReportResult {
        if (!store.consentDecided) return ReportResult.Skipped("no-consent")
        if (!store.enabled) return ReportResult.Skipped("disabled")
        val now = clock()
        val config = activeConfig(now) ?: return ReportResult.Skipped("no-valid-config")
        if (!config.enabled) return ReportResult.Skipped("remote-disabled")

        val day = utcDay(now)
        if (store.lastReportedDay == day) return ReportResult.Skipped("already-reported-today")
        if (now < store.nextAttemptAt) {
            return ReportResult.Retry("backoff", store.nextAttemptAt - now)
        }

        val (installId, deleteToken) = store.ensureIdentity()
        val body = json.encodeToString(
            PingPayload.serializer(),
            PingPayload(
                installId = installId,
                appVersion = appVersion,
                sdkMajor = sdkMajor,
                activeDate = day,
                deleteToken = deleteToken,
            ),
        )

        return withContext(Dispatchers.IO) { attempt(config, body, now) }
    }

    /** 用户点"删除我的统计数据"。凭证随请求发送，服务端确认后本地才清。 */
    suspend fun deleteData(): DeleteResult {
        val installId = store.installId
        val token = store.deleteToken
        if (installId == null || token == null) return DeleteResult.NothingToDelete
        val config = activeConfig(clock()) ?: return DeleteResult.Failed("no-valid-config")
        val endpoint = config.endpoints().firstOrNull() ?: return DeleteResult.Failed("no-endpoint")
        val body = json.encodeToString(
            DeletePayload.serializer(),
            DeletePayload(installId = installId, deleteToken = token),
        )
        return withContext(Dispatchers.IO) {
            try {
                val reply = transport.post("$endpoint/v1/delete", body)
                when {
                    reply.code in 200..299 -> {
                        store.clearIdentity()
                        DeleteResult.Deleted
                    }
                    reply.code == 403 -> DeleteResult.Failed("credential-rejected")
                    else -> DeleteResult.Failed("http-${reply.code}")
                }
            } catch (error: IOException) {
                DeleteResult.Failed("network")
            } catch (error: Exception) {
                DeleteResult.Failed("error")
            }
        }
    }

    private suspend fun attempt(config: TelemetryConfig, body: String, now: Long): ReportResult {
        var lastReason = "unknown"
        for (endpoint in config.endpoints()) {
            val reply = try {
                transport.post("$endpoint/v1/ping", body)
            } catch (_: IOException) {
                lastReason = "network"
                continue
            } catch (_: Exception) {
                lastReason = "error"
                continue
            }
            when {
                reply.code in 200..299 -> {
                    store.lastReportedDay = utcDay(now)
                    store.failureCount = 0
                    store.nextAttemptAt = 0L
                    return ReportResult.Sent
                }
                reply.code == 429 -> {
                    val delay = ((reply.retryAfterSeconds ?: 60L) * 1000L)
                        .coerceIn(MIN_DELAY_MS, MAX_DELAY_MS)
                    store.nextAttemptAt = now + delay
                    store.failureCount += 1
                    return ReportResult.Retry("rate-limited", delay)
                }
                reply.code in 500..599 -> {
                    lastReason = "server-${reply.code}"
                    continue
                }
                reply.code in 400..499 -> {
                    // 字段非法等客户端问题：重试也没用，压到一天后再试，避免打扰服务端
                    val delay = MAX_DELAY_MS
                    store.nextAttemptAt = now + delay
                    store.failureCount += 1
                    return ReportResult.Retry("client-${reply.code}", delay)
                }
                else -> {
                    lastReason = "http-${reply.code}"
                    continue
                }
            }
        }
        val delay = backoffMillis(store.failureCount, random)
        store.nextAttemptAt = now + delay
        store.failureCount = min(store.failureCount + 1, 16)
        return ReportResult.Retry(lastReason, delay)
    }

    private fun activeConfig(nowMillis: Long): TelemetryConfig? {
        val raw = store.acceptedConfigJson ?: return null
        val signature = store.acceptedConfigSignature ?: return null
        val decision = TelemetryConfigParser.parse(
            raw = raw,
            signatureBase64 = signature,
            publicKeyPem = publicKeyPem,
            nowSeconds = nowMillis / 1000,
            // 复用时不再要求版本递增：版本比较只用于"新拉到的配置"
            minimumVersionExclusive = 0,
        )
        return (decision as? ConfigDecision.Accepted)?.config?.takeIf { it.isActiveAt(nowMillis / 1000) }
    }

    companion object {
        const val MIN_DELAY_MS = 30_000L
        const val MAX_DELAY_MS = 3_600_000L

        fun utcDay(epochMillis: Long): String =
            Instant.ofEpochMilli(epochMillis).atZone(ZoneOffset.UTC).toLocalDate().toString()

        /** 30s 起指数增长，1h 封顶，±25% 抖动，避免一批设备同时打服务端。 */
        fun backoffMillis(failureCount: Int, random: Random): Long {
            val exponent = min(failureCount, 6)
            val base = MIN_DELAY_MS shl exponent
            val capped = min(base, MAX_DELAY_MS)
            val jitter = 0.75 + random.nextDouble() * 0.5
            return (capped * jitter).toLong().coerceIn(MIN_DELAY_MS, MAX_DELAY_MS)
        }
    }
}
