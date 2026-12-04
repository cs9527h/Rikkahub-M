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
 * #638 聊天链路的数值打点：API 失败分类、分页加载、读库耗时、OOM。
 *
 * 全局只保留这一份错误分类：按异常类型 + HTTP 状态码判定，不解析 message 文本，
 * 因此同一种失败在流式与非流式路径上落同一个码。
 * API 首 Token、生成速度、工具成败已收敛到各自单点写入，这里不再重复。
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
                is SocketTimeoutException, is InterruptedIOException,
                is java.util.concurrent.TimeoutException -> return ErrorCode.API_TIMEOUT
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

    private const val MAX_CHAIN_DEPTH = 8

    /** 组装请求体（多张大图 base64）时的 OOM：不经过 provider，只有会话层看得到，单独计一次。 */
    fun recordOom() {
        DiagnosticsMetrics.recordError(ErrorCode.OOM)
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
}
