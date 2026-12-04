package me.rerere.rikkahub.utils

import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLException

/**
 * #638 的真实生产测量点：API 首 Token 延迟、生成速度与错误类别。
 *
 * 只映射到固定的错误码，**不上传异常原文、堆栈、URL、模型名**。分类依据是异常类型与
 * HTTP 状态码（Ktor/OkHttp 都会把状态码带在异常 message 里），因此这里只做字符串匹配，
 * 不持有任何请求内容。
 *
 * 全部是纯函数，JVM 单测直接覆盖；调用方（[me.rerere.rikkahub.data.ai.UsageRecorder]）
 * 负责在流式请求里取时间点。
 */
internal object ApiDiagnostics {
    /** 首个内容块之前等待多久算「慢」不再由这里判断，只负责记录真实耗时。 */

    private val statusCode = Regex("""\b(4\d\d|5\d\d)\b""")

    fun classify(t: Throwable): DiagnosticsMetrics.ErrorCode {
        // 网络层异常按类型判定，避免依赖本地化 message
        var cause: Throwable? = t
        var depth = 0
        while (cause != null && depth < 6) {
            when (cause) {
                is SocketTimeoutException, is TimeoutException, is InterruptedIOException -> {
                    // InterruptedIOException 也可能是取消；取消由调用方在 ensureActive 后跳过记录
                    return DiagnosticsMetrics.ErrorCode.API_TIMEOUT
                }

                is UnknownHostException, is ConnectException -> return DiagnosticsMetrics.ErrorCode.API_NETWORK
                is SSLException -> return DiagnosticsMetrics.ErrorCode.API_NETWORK
            }
            cause = cause.cause
            depth++
        }
        val message = sequenceOf(t.message, t.cause?.message)
            .filterNotNull()
            .joinToString(" ")
        val code = statusCode.find(message)?.groupValues?.get(1)?.toIntOrNull()
        if (code != null) {
            return when {
                code == 401 || code == 403 -> DiagnosticsMetrics.ErrorCode.API_AUTH
                code == 429 -> DiagnosticsMetrics.ErrorCode.API_RATE_LIMITED
                code in 500..599 -> DiagnosticsMetrics.ErrorCode.API_SERVER
                code == 408 -> DiagnosticsMetrics.ErrorCode.API_TIMEOUT
                code in 400..499 -> DiagnosticsMetrics.ErrorCode.API_BAD_RESPONSE
                else -> DiagnosticsMetrics.ErrorCode.UNKNOWN_CLASSIFIED
            }
        }
        val lower = message.lowercase()
        return when {
            "timeout" in lower || "timed out" in lower -> DiagnosticsMetrics.ErrorCode.API_TIMEOUT
            "rate limit" in lower || "too many requests" in lower -> DiagnosticsMetrics.ErrorCode.API_RATE_LIMITED
            "unauthorized" in lower || "forbidden" in lower || "invalid api key" in lower ->
                DiagnosticsMetrics.ErrorCode.API_AUTH

            "unable to resolve host" in lower || "connection reset" in lower || "connection refused" in lower ->
                DiagnosticsMetrics.ErrorCode.API_NETWORK

            "serialization" in lower || "json" in lower || "unexpected end of stream" in lower ->
                DiagnosticsMetrics.ErrorCode.API_BAD_RESPONSE

            else -> DiagnosticsMetrics.ErrorCode.UNKNOWN_CLASSIFIED
        }
    }

    /** 生成速度：输出 token 数 ÷ 实际耗时（秒）。耗时太短或没有 token 时不产生样本。 */
    fun tokensPerSecond(completionTokens: Int, elapsedMs: Long): Int {
        if (completionTokens <= 0 || elapsedMs <= 0) return 0
        val tps = completionTokens * 1_000.0 / elapsedMs
        return tps.toInt().coerceIn(0, 100_000)
    }
}

/**
 * 计时包装：只记录真实耗时，任何异常原样抛出（不吞错、不改语义）。
 *
 * 用于备份/恢复、迁移这类「用户可感知的长操作」——指标是粗粒度毫秒直方图，
 * 不含文件名、路径、大小或内容。
 */
internal suspend fun <T> timedMetric(metric: DiagnosticsMetrics.MetricId, block: suspend () -> T): T {
    val startedAt = System.nanoTime()
    try {
        return block()
    } finally {
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
        DiagnosticsMetrics.record(metric, elapsedMs)
    }
}
