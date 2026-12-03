package me.rerere.rikkahub.data.sync.webdav

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * RM-047：WebDAV 失败分类与重试边界。
 *
 * 这些用例只碰纯逻辑，不联网：注入 [WebDavRetry] 的 sleeper，因此不会真的等待。
 */
class WebDavRetryTest {

    @Test
    fun `only transient failures are marked retryable`() {
        assertTrue(webDavFailureOfStatus(408).transient)
        assertTrue(webDavFailureOfStatus(429).transient)
        assertTrue(webDavFailureOfStatus(500).transient)
        assertTrue(webDavFailureOfStatus(503).transient)

        assertFalse(webDavFailureOfStatus(401).transient)
        assertFalse(webDavFailureOfStatus(403).transient)
        assertFalse(webDavFailureOfStatus(404).transient)
        assertFalse(webDavFailureOfStatus(409).transient)
        assertFalse(webDavFailureOfStatus(423).transient)
        assertFalse(webDavFailureOfStatus(507).transient)
    }

    @Test
    fun `status codes map onto named failures`() {
        assertEquals(WebDavFailure.AUTH, webDavFailureOfStatus(403))
        assertEquals(WebDavFailure.NOT_FOUND, webDavFailureOfStatus(404))
        assertEquals(WebDavFailure.CONFLICT, webDavFailureOfStatus(409))
        assertEquals(WebDavFailure.LOCKED, webDavFailureOfStatus(423))
        assertEquals(WebDavFailure.QUOTA, webDavFailureOfStatus(507))
        assertEquals(WebDavFailure.TIMEOUT, webDavFailureOfStatus(408))
        assertEquals(WebDavFailure.RATE_LIMIT, webDavFailureOfStatus(429))
        assertEquals(WebDavFailure.SERVER, webDavFailureOfStatus(502))
        assertEquals(WebDavFailure.UNKNOWN, webDavFailureOfStatus(418))
    }

    @Test
    fun `io errors in the cause chain keep their own classification`() {
        assertEquals(
            WebDavFailure.TIMEOUT,
            webDavFailureOf(IOException("wrapper", SocketTimeoutException("read timed out"))),
        )
        assertEquals(
            WebDavFailure.NETWORK,
            webDavFailureOf(UnknownHostException("dav.example.com")),
        )
        assertEquals(
            WebDavFailure.NETWORK,
            webDavFailureOf(ConnectException("connection refused")),
        )
    }

    @Test
    fun `local download write failure is its own non-retryable class`() {
        val failure = webDavFailureOf(WebDavLocalDownloadException(IOException("synthetic ENOSPC")))
        assertEquals(WebDavFailure.LOCAL_WRITE, failure)
        assertFalse("本地写盘失败重试没有意义", failure.transient)
    }

    @Test
    fun `webdav exception is classified by its status code, not by the wrapper`() {
        val auth = WebDavException("Failed to put: 401", 401, "")
        assertEquals(WebDavFailure.AUTH, webDavFailureOf(auth))
        assertEquals(WebDavFailure.AUTH, webDavFailureOf(IOException("wrapped", auth)))
    }

    @Test
    fun `transient failure retries and returns the successful attempt`() = runTest {
        val delays = mutableListOf<Long>()
        val retry = WebDavRetry(sleeper = { delays += it })
        var attempts = 0

        val result = retry.run { attempt ->
            attempts = attempt
            if (attempt < 3) throw IOException("flaky network")
            "ok"
        }

        assertEquals("ok", result)
        assertEquals(3, attempts)
        assertEquals(listOf(400L, 800L), delays)
    }

    @Test
    fun `auth failure is not retried`() = runTest {
        val retry = WebDavRetry(sleeper = { })
        var attempts = 0

        val error = runCatching {
            retry.run<Unit> {
                attempts += 1
                throw WebDavException("Failed to put: 401", 401, "")
            }
        }.exceptionOrNull()

        assertEquals(1, attempts)
        assertTrue(error is WebDavException)
        assertEquals(401, (error as WebDavException).statusCode)
    }

    @Test
    fun `quota failure is not retried`() = runTest {
        val retry = WebDavRetry(sleeper = { })
        var attempts = 0

        runCatching {
            retry.run<Unit> {
                attempts += 1
                throw WebDavException("507 Insufficient Storage", 507, "")
            }
        }

        assertEquals(1, attempts)
    }

    @Test
    fun `cancellation propagates untouched`() = runTest {
        val retry = WebDavRetry(sleeper = { })
        val cancelled = CancellationException("user cancelled")
        var attempts = 0

        val thrown = runCatching {
            retry.run<Unit> {
                attempts += 1
                throw cancelled
            }
        }.exceptionOrNull()

        assertSame(cancelled, thrown)
        assertEquals(1, attempts)
    }

    @Test
    fun `attempts stop at maxAttempts and rethrow the last failure`() = runTest {
        val delays = mutableListOf<Long>()
        val retry = WebDavRetry(maxAttempts = 2, initialDelayMillis = 50, sleeper = { delays += it })
        var attempts = 0

        val error = runCatching {
            retry.run<Unit> {
                attempts += 1
                throw IOException("still offline")
            }
        }.exceptionOrNull()

        assertEquals(2, attempts)
        assertEquals(listOf(50L), delays)
        assertTrue(error is IOException)
    }
}
