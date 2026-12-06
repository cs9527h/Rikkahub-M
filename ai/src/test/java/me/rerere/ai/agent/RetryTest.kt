package me.rerere.ai.agent

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import me.rerere.ai.util.HttpException
import me.rerere.ai.util.HttpFailureException
import me.rerere.ai.util.httpStatus
import me.rerere.ai.util.rateLimitEntitlementException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class RetryTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `io failures are retried with exponential delays`() = runTest {
        var calls = 0
        val attempts = mutableListOf<RetryAttempt>()

        val result = withRetry(RetryPolicy.NETWORK, onRetry = { attempts += it }) {
            calls++
            if (calls < 3) throw IOException("timeout")
            "ok"
        }

        assertEquals("ok", result)
        assertEquals(listOf(1, 2), attempts.map { it.retry })
        // 1s、2s 各带 ±25% 抖动
        assertTrue(attempts[0].delay in 750.milliseconds..1250.milliseconds)
        assertTrue(attempts[1].delay in 1500.milliseconds..2500.milliseconds)
        assertTrue(currentTime in 2_250L..3_750L)
        assertFalse(attempts.any { it.honoredServerHint })
    }

    @Test
    fun `backoff is capped by max delay`() {
        val policy = RetryPolicy(
            maxRetries = 10,
            initialDelay = 1.seconds,
            maxDelay = 5.seconds,
            jitterRatio = 0.0,
        )
        assertEquals(1.seconds, policy.backoffDelay(retry = 1, random = 0.5))
        assertEquals(4.seconds, policy.backoffDelay(retry = 3, random = 0.5))
        // 第 5 次理论值 16s，被 maxDelay 截断
        assertEquals(5.seconds, policy.backoffDelay(retry = 5, random = 0.5))
        // 位移再大也不会溢出成负数
        assertEquals(5.seconds, policy.backoffDelay(retry = 40, random = 0.5))
    }

    @Test
    fun `jitter stays within the configured band`() {
        val policy = RetryPolicy(maxRetries = 3, initialDelay = 2.seconds, jitterRatio = 0.25)
        assertEquals(1_500.milliseconds, policy.backoffDelay(retry = 1, random = 0.0))
        assertEquals(2_000.milliseconds, policy.backoffDelay(retry = 1, random = 0.5))
        assertEquals(2_500.milliseconds, policy.backoffDelay(retry = 1, random = 1.0))
    }

    @Test
    fun `honors retry-after header from 429`() = runTest {
        var calls = 0
        val attempts = mutableListOf<RetryAttempt>()

        val result = withRetry(RetryPolicy.NETWORK, onRetry = { attempts += it }) {
            calls++
            if (calls == 1) throw HttpFailureException(IOException("rate limited"), 429, 7.seconds)
            "ok"
        }

        assertEquals("ok", result)
        assertEquals(listOf(7.seconds), attempts.map { it.delay })
        assertTrue(attempts.single().honoredServerHint)
        assertEquals(7_000L, currentTime)
    }

    @Test
    fun `retry-after is clamped by max delay`() = runTest {
        val attempts = mutableListOf<RetryAttempt>()
        runCatching {
            withRetry(
                RetryPolicy(maxRetries = 1, initialDelay = 1.seconds, maxDelay = 5.seconds),
                onRetry = { attempts += it },
            ) {
                throw HttpFailureException(IOException("rate limited"), 429, 120.seconds)
            }
        }

        assertEquals(listOf(5.seconds), attempts.map { it.delay })
    }

    @Test
    fun `server errors are retried and client errors are not`() = runTest {
        var serverCalls = 0
        withRetry(RetryPolicy.NETWORK) {
            serverCalls++
            if (serverCalls == 1) throw HttpFailureException(IOException("bad gateway"), 503)
            "ok"
        }
        assertEquals(2, serverCalls)

        var authCalls = 0
        val error = runCatching {
            withRetry(RetryPolicy.NETWORK) {
                authCalls++
                throw HttpFailureException(IOException("unauthorized"), 401)
            }
        }.exceptionOrNull()

        assertTrue(error is HttpFailureException)
        assertEquals(1, authCalls)
    }

    @Test
    fun `429 without retry-after falls back to local backoff`() = runTest {
        val attempts = mutableListOf<RetryAttempt>()
        runCatching {
            withRetry(RetryPolicy.NETWORK, onRetry = { attempts += it }) {
                throw HttpException("slow down", statusCode = 429)
            }
        }

        assertEquals(3, attempts.size)
        assertFalse(attempts.any { it.honoredServerHint })
    }

    @Test
    fun `zero quota entitlement is not retried even though it is a 429`() = runTest {
        var calls = 0
        val error = runCatching {
            withRetry(RetryPolicy.NETWORK) {
                calls++
                // 账号在这个通道的 RPM 是 0/0：再等三次也不会好，必须立刻停
                throw rateLimitEntitlementException(
                    429,
                    """{"error":"Too many requests. Requests per Minute (actual/limit): 0/0"}""",
                )!!
            }
        }.exceptionOrNull()

        assertEquals(1, calls)
        assertTrue(error is HttpException)
    }

    @Test
    fun `non-retryable 429 entitlement error is not retried`() = runTest {
        // 账号在这条通道额度为 0：即便被流式路径补上了 429 状态码，retryable=false 也必须
        // 压过「429 就该重试」的通用规则，不能白等三次退避。
        var calls = 0
        val attempts = mutableListOf<RetryAttempt>()
        val error = runCatching {
            withRetry(RetryPolicy.NETWORK, onRetry = { attempts += it }) {
                calls++
                throw HttpException(
                    "该账号在此接口的请求额度为 0",
                    statusCode = 429,
                    retryable = false,
                )
            }
        }.exceptionOrNull()

        assertEquals(1, calls)
        assertTrue(attempts.isEmpty())
        assertTrue(error is HttpException)
        assertEquals(429, error!!.httpStatus())
    }

    @Test
    fun `gives up after max retries`() = runTest {
        var calls = 0

        val error = runCatching {
            withRetry(RetryPolicy.NETWORK) {
                calls++
                throw IOException("offline")
            }
        }.exceptionOrNull()

        assertTrue(error is IOException)
        assertEquals(4, calls)
    }

    @Test
    fun `other errors are thrown without retrying`() = runTest {
        var calls = 0

        val error = runCatching {
            withRetry(RetryPolicy.NETWORK) {
                calls++
                throw IllegalStateException("bad request")
            }
        }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
        assertEquals(1, calls)
    }

    @Test
    fun `io failure caused by cancellation is not retried`() = runTest {
        var calls = 0

        val job = launch {
            withRetry(RetryPolicy(maxRetries = 3, initialDelay = Duration.ZERO)) {
                calls++
                // 停止生成时，底层连接会以 IOException("Canceled") 结束请求
                currentCoroutineContext().cancel()
                throw IOException("Canceled")
            }
        }
        job.join()

        assertTrue(job.isCancelled)
        assertEquals(1, calls)
    }
}
