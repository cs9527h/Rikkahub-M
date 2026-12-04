package me.rerere.rikkahub.utils

import kotlinx.serialization.SerializationException
import me.rerere.ai.util.httpStatus
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * #638：把模型请求失败映射到固定的诊断错误码。
 *
 * 只看异常**类型**与 HTTP 状态码，不读 message、不读响应体——异常文案里可能带请求 URL、
 * 头部或服务端回显，任何一项都不允许进诊断链路。认不出的统一落到 `unknown_classified`，
 * 让「未知错误占比」本身成为一个可观察的量，而不是硬猜一个看起来合理的类别。
 */
internal object ApiFailureClassifier {

    fun classify(error: Throwable): DiagnosticsMetrics.ErrorCode {
        // 先看 HTTP 状态：这是最确定的信号，优先于底层 IO 异常类型
        val status = error.httpStatus()
        if (status != null) {
            return when {
                status == 408 -> DiagnosticsMetrics.ErrorCode.API_TIMEOUT
                status == 429 -> DiagnosticsMetrics.ErrorCode.API_RATE_LIMITED
                status == 401 || status == 403 -> DiagnosticsMetrics.ErrorCode.API_AUTH
                status in 500..599 -> DiagnosticsMetrics.ErrorCode.API_SERVER
                else -> DiagnosticsMetrics.ErrorCode.API_BAD_RESPONSE
            }
        }
        return when (error) {
            is SocketTimeoutException, is InterruptedIOException -> DiagnosticsMetrics.ErrorCode.API_TIMEOUT
            is UnknownHostException, is ConnectException, is SocketException, is SSLException ->
                DiagnosticsMetrics.ErrorCode.API_NETWORK

            is SerializationException -> DiagnosticsMetrics.ErrorCode.API_BAD_RESPONSE
            is IOException -> DiagnosticsMetrics.ErrorCode.API_NETWORK
            else -> DiagnosticsMetrics.ErrorCode.UNKNOWN_CLASSIFIED
        }
    }

    /**
     * 计数指标：超时单独记一条，其余失败合到 `api_error_count`。
     * 错误码本身已经在 `errors[]` 里按 code 分开，这里只保证两个既有指标不再恒为 0。
     */
    fun countMetricFor(code: DiagnosticsMetrics.ErrorCode): DiagnosticsMetrics.MetricId =
        if (code == DiagnosticsMetrics.ErrorCode.API_TIMEOUT) DiagnosticsMetrics.MetricId.API_TIMEOUT_COUNT
        else DiagnosticsMetrics.MetricId.API_ERROR_COUNT
}
