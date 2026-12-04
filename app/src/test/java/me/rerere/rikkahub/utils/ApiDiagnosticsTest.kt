package me.rerere.rikkahub.utils

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * #638 API 错误分类的固定映射。
 *
 * 这些用例只校验「异常 → 固定错误码」这一步；上传体里不允许出现异常原文，
 * 由 DiagnosticsMetrics 的白名单序列化保证（另一组用例覆盖）。
 */
class ApiDiagnosticsTest {
    @Test
    fun `socket timeout maps to api timeout`() {
        assertEquals(
            DiagnosticsMetrics.ErrorCode.API_TIMEOUT,
            ApiDiagnostics.classify(SocketTimeoutException("Read timed out")),
        )
    }

    @Test
    fun `dns and connect failures map to network`() {
        assertEquals(
            DiagnosticsMetrics.ErrorCode.API_NETWORK,
            ApiDiagnostics.classify(UnknownHostException("api.example.com")),
        )
        assertEquals(
            DiagnosticsMetrics.ErrorCode.API_NETWORK,
            ApiDiagnostics.classify(ConnectException("Connection refused")),
        )
        assertEquals(
            DiagnosticsMetrics.ErrorCode.API_NETWORK,
            ApiDiagnostics.classify(SSLHandshakeException("handshake failed")),
        )
    }

    @Test
    fun `http status codes map without reading bodies`() {
        assertEquals(
            DiagnosticsMetrics.ErrorCode.API_AUTH,
            ApiDiagnostics.classify(IOException("Client request invalid: 401 Unauthorized")),
        )
        assertEquals(
            DiagnosticsMetrics.ErrorCode.API_RATE_LIMITED,
            ApiDiagnostics.classify(IOException("429 Too Many Requests")),
        )
        assertEquals(
            DiagnosticsMetrics.ErrorCode.API_SERVER,
            ApiDiagnostics.classify(IOException("503 Service Unavailable")),
        )
        assertEquals(
            DiagnosticsMetrics.ErrorCode.API_TIMEOUT,
            ApiDiagnostics.classify(IOException("408 Request Timeout")),
        )
    }

    @Test
    fun `wrapped cause is unwrapped before classification`() {
        val wrapped = IllegalStateException("request failed", SocketTimeoutException("timeout"))
        assertEquals(DiagnosticsMetrics.ErrorCode.API_TIMEOUT, ApiDiagnostics.classify(wrapped))
    }

    @Test
    fun `unknown failures stay in the fixed unknown bucket`() {
        assertEquals(
            DiagnosticsMetrics.ErrorCode.UNKNOWN_CLASSIFIED,
            ApiDiagnostics.classify(IllegalStateException("something odd")),
        )
    }

    @Test
    fun `tokens per second is bounded and ignores empty samples`() {
        assertEquals(0, ApiDiagnostics.tokensPerSecond(0, 1_000))
        assertEquals(0, ApiDiagnostics.tokensPerSecond(10, 0))
        assertEquals(20, ApiDiagnostics.tokensPerSecond(20, 1_000))
        assertEquals(200, ApiDiagnostics.tokensPerSecond(100, 500))
        assertEquals(100_000, ApiDiagnostics.tokensPerSecond(100_000, 1))
    }
}
