package me.rerere.rikkahub.utils

import me.rerere.ai.util.httpStatus
import me.rerere.rikkahub.utils.DiagnosticsMetrics.ErrorCode
import me.rerere.rikkahub.utils.DiagnosticsMetrics.MetricId
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException

/**
 * #638 聊天链路的数值打点：API 首 Token、API 失败分类、工具执行成败。
 *
 * 只上报枚举码与耗时；异常 message、堆栈、URL、请求体一律不进诊断载荷——
 * 那些可能含密钥、路径或用户正文。分类顺序与重试策略保持一致：
 * 先看 HTTP 状态码，再看 IO 类型，最后落到 [ErrorCode.UNKNOWN_CLASSIFIED]。
 */
object DiagnosticsChatMetrics {

    /** 把一次生成失败映射到固定错误码。取消不是失败，调用方不应把它传进来。 */
    fun classify(error: Throwable): ErrorCode {
        if (error is CancellationException) return ErrorCode.UNKNOWN_CLASSIFIED
        if (error is OutOfMemoryError) return ErrorCode.OOM

        val status = runCatching { error.httpStatus() }.getOrNull()
        if (status != null) return when {
            status == 408 -> ErrorCode.API_TIMEOUT
            status == 429 -> ErrorCode.API_RATE_LIMITED
            status == 401 || status == 403 -> ErrorCode.API_AUTH
            status in 500..599 -> ErrorCode.API_SERVER
            status in 400..499 -> ErrorCode.API_BAD_RESPONSE
            else -> ErrorCode.UNKNOWN_CLASSIFIED
        }

        var cursor: Throwable? = error
        var depth = 0
        while (cursor != null && depth < MAX_CHAIN_DEPTH) {
            when (cursor) {
                is SocketTimeoutException, is InterruptedIOException -> return ErrorCode.API_TIMEOUT
                is UnknownHostException, is ConnectException, is SocketException -> return ErrorCode.API_NETWORK
                is SerializationException -> return ErrorCode.API_BAD_RESPONSE
                // 其它 IOException 只能是「连上了但读写出错」：断流、TLS、DNS 之外的中断都归到这里
                is IOException -> return ErrorCode.API_NETWORK
            }
            cursor = cursor.cause
            depth++
        }
        return ErrorCode.UNKNOWN_CLASSIFIED
    }

    /** 一次生成失败：错误码 + 失败总数。取消不计。 */
    fun recordApiFailure(error: Throwable) {
        if (error is CancellationException) return
        DiagnosticsMetrics.increment(MetricId.API_ERROR_COUNT)
        if (error is OutOfMemoryError) {
            DiagnosticsMetrics.recordError(ErrorCode.OOM)
            return
        }
        val code = classify(error)
        DiagnosticsMetrics.recordError(code)
        if (code == ErrorCode.API_TIMEOUT) {
            DiagnosticsMetrics.increment(MetricId.API_TIMEOUT_COUNT)
        }
    }

    /** 首 Token 延迟：只接受非负值，异常时钟（负延迟）直接丢弃。 */
    fun recordFirstToken(latencyMs: Long) {
        if (latencyMs < 0) return
        DiagnosticsMetrics.record(MetricId.API_FIRST_TOKEN_MS, latencyMs)
    }

    /** 生成速度：用输出 Token 数除以整轮耗时，取整 TPS；耗时或 Token 缺失时不上报。 */
    fun recordGenerationSpeed(outputTokens: Long, elapsedMs: Long) {
        if (outputTokens <= 0 || elapsedMs <= 0) return
        val tps = (outputTokens * 1_000L) / elapsedMs
        DiagnosticsMetrics.record(MetricId.API_GEN_SPEED_TPS, tps)
    }

    /**
     * 打开会话的分页加载：一次记录页面加载耗时与本次加载的消息条数。
     * 消息条数按「本次进内存的节点数」计，不区分分页来源；异常值一律丢弃。
     */
    fun recordPageLoad(elapsedMs: Long, messageCount: Int) {
        if (elapsedMs < 0) return
        DiagnosticsMetrics.record(MetricId.CHAT_PAGE_LOAD_MS, elapsedMs)
        if (messageCount > 0) {
            DiagnosticsMetrics.record(MetricId.CHAT_MESSAGES_BUCKET, messageCount.toLong())
        }
    }

    /** 单条 Room 查询的耗时；调用方保证只在读库路径上用。 */
    fun recordDbQuery(elapsedMs: Long) {
        if (elapsedMs < 0) return
        DiagnosticsMetrics.record(MetricId.DB_QUERY_MS, elapsedMs)
    }

    fun recordToolExecuted(success: Boolean) {
        DiagnosticsMetrics.increment(if (success) MetricId.TOOL_EXEC_SUCCESS else MetricId.TOOL_EXEC_FAILURE)
    }

    private const val MAX_CHAIN_DEPTH = 8
}
