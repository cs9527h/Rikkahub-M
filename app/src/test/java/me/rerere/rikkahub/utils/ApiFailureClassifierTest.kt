package me.rerere.rikkahub.utils

import me.rerere.ai.util.HttpFailureException
import me.rerere.rikkahub.utils.DiagnosticsMetrics.ErrorCode
import me.rerere.rikkahub.utils.DiagnosticsMetrics.MetricId
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

/**
 * #638：模型请求失败只映射到固定错误码，且绝不读异常 message。
 *
 * 这里锁住三件事：
 * 1. 状态码优先于底层 IO 类型（一个被包了几层的 429 不能算成「网络」）；
 * 2. 认不出的异常落到 `unknown_classified`，不硬猜；
 * 3. 超时单独计入 `api_timeout_count`，其余计入 `api_error_count`。
 */
class ApiFailureClassifierTest {

    @Test
    fun `http status wins over the underlying io type`() {
        val wrapped = HttpFailureException(ConnectException("secret host"), statusCode = 429)
        assertEquals(ErrorCode.API_RATE_LIMITED, ApiFailureClassifier.classify(wrapped))
        assertEquals(ErrorCode.API_AUTH, ApiFailureClassifier.classify(HttpFailureException(IOException("x"), 401)))
        assertEquals(ErrorCode.API_SERVER, ApiFailureClassifier.classify(HttpFailureException(IOException("x"), 503)))
        assertEquals(ErrorCode.API_TIMEOUT, ApiFailureClassifier.classify(HttpFailureException(IOException("x"), 408)))
        assertEquals(
            ErrorCode.API_BAD_RESPONSE,
            ApiFailureClassifier.classify(HttpFailureException(IOException("x"), 422)),
        )
    }

    @Test
    fun `network failures are separated from timeouts`() {
        assertEquals(ErrorCode.API_TIMEOUT, ApiFailureClassifier.classify(SocketTimeoutException("t")))
        assertEquals(ErrorCode.API_NETWORK, ApiFailureClassifier.classify(UnknownHostException("h")))
        assertEquals(ErrorCode.API_NETWORK, ApiFailureClassifier.classify(SocketException("s")))
        assertEquals(ErrorCode.API_NETWORK, ApiFailureClassifier.classify(SSLHandshakeException("cert")))
        assertEquals(ErrorCode.API_NETWORK, ApiFailureClassifier.classify(IOException("io")))
    }

    @Test
    fun `unknown failures are labelled instead of guessed`() {
        assertEquals(ErrorCode.UNKNOWN_CLASSIFIED, ApiFailureClassifier.classify(IllegalStateException("boom")))
        assertEquals(ErrorCode.UNKNOWN_CLASSIFIED, ApiFailureClassifier.classify(RuntimeException("boom")))
    }

    @Test
    fun `timeout has its own counter and everything else shares the error counter`() {
        assertEquals(MetricId.API_TIMEOUT_COUNT, ApiFailureClassifier.countMetricFor(ErrorCode.API_TIMEOUT))
        assertEquals(MetricId.API_ERROR_COUNT, ApiFailureClassifier.countMetricFor(ErrorCode.API_AUTH))
        assertEquals(MetricId.API_ERROR_COUNT, ApiFailureClassifier.countMetricFor(ErrorCode.API_NETWORK))
        assertEquals(MetricId.API_ERROR_COUNT, ApiFailureClassifier.countMetricFor(ErrorCode.UNKNOWN_CLASSIFIED))
    }
}
