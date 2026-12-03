package me.rerere.rikkahub.data.sync.s3

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.data.sync.TransientRetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * RM-047 S3 侧：分类与「只重试瞬时失败」的边界。
 *
 * 重试循环本身和 WebDAV 共用 `TransientRetry`，这里验证 S3 的判定接进循环后的行为。
 */
class S3FailureTest {

    @Test
    fun `status codes separate retryable from permanent`() {
        assertTrue(s3FailureOfStatus(408).transient)
        assertTrue(s3FailureOfStatus(429).transient)
        assertTrue(s3FailureOfStatus(500).transient)
        assertTrue(s3FailureOfStatus(503).transient)

        assertFalse(s3FailureOfStatus(401).transient)
        assertFalse(s3FailureOfStatus(403).transient)
        assertFalse(s3FailureOfStatus(404).transient)
        assertFalse(s3FailureOfStatus(409).transient)
        assertFalse(s3FailureOfStatus(507).transient)
    }

    @Test
    fun `s3 exception keeps its status code through a cause chain`() {
        val slowDown = S3Exception("SlowDown", "", 503)
        assertEquals(S3Failure.SERVER, s3FailureOf(slowDown))
        assertEquals(S3Failure.SERVER, s3FailureOf(IOException("wrapped", slowDown)))
        assertEquals(S3Failure.AUTH, s3FailureOf(S3Exception("SignatureDoesNotMatch", "", 403)))
        assertEquals(S3Failure.QUOTA, s3FailureOf(S3Exception("InsufficientStorage", "", 507)))
    }

    @Test
    fun `io failures are classified by the most specific cause`() {
        assertEquals(S3Failure.TIMEOUT, s3FailureOf(SocketTimeoutException("read timed out")))
        assertEquals(
            S3Failure.TIMEOUT,
            s3FailureOf(IOException("wrapper", SocketTimeoutException("read timed out"))),
        )
        assertEquals(S3Failure.NETWORK, s3FailureOf(UnknownHostException("bucket.example.com")))
        // 没有状态码的 S3Exception 不能被当成永久失败以外的类型
        assertEquals(S3Failure.UNKNOWN, s3FailureOf(S3Exception("no status", "")))
    }

    @Test
    fun `transient upload failure is retried and then surfaces`() = runTest {
        val retry = TransientRetry(isTransient = { s3FailureOf(it).transient }, sleeper = { })
        var attempts = 0

        val error = runCatching {
            retry.run<Unit> {
                attempts += 1
                throw S3Exception("SlowDown", "", 503)
            }
        }.exceptionOrNull()

        assertEquals(3, attempts)
        assertTrue(error is S3Exception)
    }

    @Test
    fun `signature errors are not retried`() = runTest {
        val retry = TransientRetry(isTransient = { s3FailureOf(it).transient }, sleeper = { })
        var attempts = 0

        runCatching {
            retry.run<Unit> {
                attempts += 1
                throw S3Exception("SignatureDoesNotMatch", "", 403)
            }
        }

        assertEquals(1, attempts)
    }

    @Test
    fun `cancellation during a retry loop is not swallowed`() = runTest {
        val retry = TransientRetry(isTransient = { s3FailureOf(it).transient }, sleeper = { })
        val cancelled = CancellationException("stopped")
        var attempts = 0

        val thrown = runCatching {
            retry.run<Unit> {
                attempts += 1
                throw cancelled
            }
        }.exceptionOrNull()

        assertEquals(1, attempts)
        assertTrue(thrown is CancellationException)
    }

    @Test
    fun `local write failure is its own non-retryable class`() {
        val failure = s3FailureOf(S3LocalWriteException(IOException("synthetic ENOSPC")))
        assertEquals(S3Failure.LOCAL_WRITE, failure)
        assertFalse("本地写盘失败重试没有意义", failure.transient)
    }
}
