package me.rerere.ai.util

import me.rerere.ai.agent.isRetryableFailure
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class RetryAfterTest {
    // Wed, 21 Oct 2015 07:28:00 GMT
    private val httpDate = 1_445_412_480_000L

    @Test
    fun `reads delta seconds`() {
        assertEquals(120.seconds, RetryAfter.parse("120"))
        assertEquals(1_500.milliseconds, RetryAfter.parse("1.5"))
    }

    @Test
    fun `rejects useless values`() {
        assertNull(RetryAfter.parse(null))
        assertNull(RetryAfter.parse(""))
        assertNull(RetryAfter.parse("   "))
        assertNull(RetryAfter.parse("0"))
        assertNull(RetryAfter.parse("-30"))
        assertNull(RetryAfter.parse("soon"))
    }

    @Test
    fun `caps absurd waits`() {
        // 一天的重试提示没有意义，按 1 小时封顶，交给策略再截断
        assertEquals(3600.seconds, RetryAfter.parse("86400"))
    }

    @Test
    fun `reads http date`() {
        val hint = RetryAfter.parse("Wed, 21 Oct 2015 07:28:00 GMT", nowMillis = httpDate - 30_000L)
        assertEquals(30.seconds, hint)
    }

    @Test
    fun `ignores http date in the past`() {
        assertNull(RetryAfter.parse("Wed, 21 Oct 2015 07:28:00 GMT", nowMillis = httpDate + 1_000L))
    }

    @Test
    fun `attaches status code and hint to network failures`() {
        val response = response(code = 429, retryAfter = "12")
        val failure = IOException("stream closed").withHttpHint(response)

        val wrapped = failure as? HttpFailureException
        assertTrue(wrapped != null)
        assertEquals(429, wrapped?.statusCode)
        assertEquals(12.seconds, wrapped?.retryAfter)

        // 走重试判断：429 值得重试，401 不值得
        assertTrue(isRetryableFailure(failure))
        assertFalse(isRetryableFailure(IOException("unauthorized").withHttpHint(response(code = 401))))
    }

    @Test
    fun `successful responses are not wrapped`() {
        val original = IOException("stream closed")
        assertEquals(original, original.withHttpHint(response(code = 200)))
    }

    @Test
    fun `structured errors keep their message and gain the status`() {
        val detail = HttpException("model overloaded")
        val failure = detail.withHttpHint(response(code = 503))

        val wrapped = failure as? HttpException
        assertTrue(wrapped != null)
        assertEquals("model overloaded", wrapped?.message)
        assertEquals(503, wrapped?.statusCode)
    }

    private fun response(code: Int, retryAfter: String? = null): Response =
        Response.Builder()
            .request(Request.Builder().url("https://example.com/v1/chat").build())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("test")
            .apply { retryAfter?.let { header("Retry-After", it) } }
            .build()
}
