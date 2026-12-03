package me.rerere.rikkahub.service

import me.rerere.mediagen.model.MediaGenerationStatus
import me.rerere.mediagen.provider.providers.MediaGenerationApiException
import me.rerere.rikkahub.data.model.MediaFailureKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * 失败分类：可重试与不可重试分开，界面据此决定还给不给出「重试」。
 */
class MediaFailureTest {
    private fun api(statusCode: Int) = MediaGenerationApiException(
        provider = "fixture",
        statusCode = statusCode,
        code = "code-$statusCode",
        message = "upstream rejected",
    )

    @Test
    fun transientAndServerFailuresStayRetryable() {
        listOf(408, 425, 429, 500, 502, 503, 504, 599).forEach { status ->
            val failure = MediaFailurePolicy.fromThrowable(api(status), "HTTP $status")
            assertTrue("$status should be retryable", failure.retryable)
        }
        assertEquals(MediaFailureKind.TIMEOUT, MediaFailurePolicy.fromThrowable(api(408), "").kind)
        assertEquals(MediaFailureKind.RATE_LIMITED, MediaFailurePolicy.fromThrowable(api(429), "").kind)
        assertEquals(MediaFailureKind.SERVER_ERROR, MediaFailurePolicy.fromThrowable(api(503), "").kind)
    }

    @Test
    fun rejectedRequestsAreNotRetryable() {
        listOf(400, 404, 409, 413, 422).forEach { status ->
            val failure = MediaFailurePolicy.fromThrowable(api(status), "HTTP $status")
            assertFalse("$status should not be retryable", failure.retryable)
            assertEquals(MediaFailureKind.INVALID_REQUEST, failure.kind)
        }
    }

    @Test
    fun authenticationAndQuotaFailuresAreNotRetryable() {
        val unauthorized = MediaFailurePolicy.fromThrowable(api(401), "HTTP 401")
        assertEquals(MediaFailureKind.AUTHENTICATION, unauthorized.kind)
        assertFalse(unauthorized.retryable)

        assertFalse(MediaFailurePolicy.fromThrowable(api(403), "").retryable)
        val quota = MediaFailurePolicy.fromThrowable(api(402), "insufficient balance")
        assertEquals(MediaFailureKind.QUOTA_EXCEEDED, quota.kind)
        assertFalse(quota.retryable)
        assertFalse(MediaFailureKind.QUOTA_EXCEEDED.retryable)
    }

    @Test
    fun networkErrorsAreRetryableAndKeepTheirOwnKind() {
        val timeout = MediaFailurePolicy.fromThrowable(SocketTimeoutException("read timed out"), "超时")
        assertEquals(MediaFailureKind.TIMEOUT, timeout.kind)
        assertTrue(timeout.retryable)

        val io = MediaFailurePolicy.fromThrowable(IOException("connection reset"), "连接被重置")
        assertEquals(MediaFailureKind.TRANSIENT, io.kind)
        assertTrue(io.retryable)
    }

    @Test
    fun typedFailuresKeepTheirClassificationAndMessage() {
        val failure = MediaFailurePolicy.fromThrowable(
            MediaFailureException(MediaFailureKind.PROVIDER_MISSING, "厂商已删除"),
            "厂商已删除",
        )
        assertEquals(MediaFailureKind.PROVIDER_MISSING, failure.kind)
        assertEquals("厂商已删除", failure.message)
        assertFalse(failure.retryable)
    }

    @Test
    fun unknownErrorsStayRetryableAndCarryDisplayMessage() {
        val failure = MediaFailurePolicy.fromThrowable(IllegalStateException("boom"), "生成失败: boom")
        assertEquals(MediaFailureKind.UNKNOWN, failure.kind)
        assertTrue(failure.retryable)
        assertEquals("生成失败: boom", failure.message)
    }

    @Test
    fun serverTerminalStatesMapToTheirOwnKinds() {
        assertEquals(
            MediaFailureKind.REMOTE_CANCELLED,
            MediaFailurePolicy.fromTaskStatus(MediaGenerationStatus.CANCELLED, message = "已撤销").kind,
        )
        val expired = MediaFailurePolicy.fromTaskStatus(MediaGenerationStatus.EXPIRED, message = "已过期")
        assertEquals(MediaFailureKind.EXPIRED, expired.kind)
        assertTrue(expired.retryable)
        assertEquals(
            MediaFailureKind.UNKNOWN,
            MediaFailurePolicy.fromTaskStatus(MediaGenerationStatus.FAILED, message = "失败").kind,
        )
    }

    @Test
    fun storageRoundTripFallsBackToRetryableForUnknownValues() {
        MediaFailureKind.entries.forEach { kind ->
            assertEquals(kind, MediaFailureKind.fromStorage(kind.name))
        }
        assertEquals(null, MediaFailureKind.fromStorage(null))
        assertEquals(null, MediaFailureKind.fromStorage("SOMETHING_ELSE"))
        // 旧记录没有分类：保持可以重试
        assertTrue(MediaFailureKind.retryable(null))
        assertFalse(MediaFailureKind.retryable(MediaFailureKind.AUTHENTICATION))
    }
}
