package me.rerere.rikkahub.utils

import me.rerere.ai.util.HttpException
import me.rerere.ai.util.HttpFailureException
import me.rerere.rikkahub.utils.DiagnosticsMetrics.ErrorCode
import me.rerere.rikkahub.utils.DiagnosticsMetrics.MetricId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException

/**
 * #638 API 失败分类的契约：同一个错误必须稳定落在一个固定码上，
 * 并且只有真的失败才计数（用户取消不算）。
 */
class DiagnosticsChatMetricsTest {

    @Before
    fun setUp() {
        DiagnosticsMetrics.setCollectionEnabled(true)
    }

    @After
    fun tearDown() {
        DiagnosticsMetrics.setCollectionEnabled(false)
    }

    @Test
    fun `http status maps to the matching fixed code`() {
        assertEquals(ErrorCode.API_TIMEOUT, DiagnosticsChatMetrics.classify(HttpException("t", 408)))
        assertEquals(ErrorCode.API_RATE_LIMITED, DiagnosticsChatMetrics.classify(HttpException("t", 429)))
        assertEquals(ErrorCode.API_AUTH, DiagnosticsChatMetrics.classify(HttpException("t", 401)))
        assertEquals(ErrorCode.API_AUTH, DiagnosticsChatMetrics.classify(HttpException("t", 403)))
        assertEquals(ErrorCode.API_SERVER, DiagnosticsChatMetrics.classify(HttpException("t", 503)))
        assertEquals(ErrorCode.API_BAD_RESPONSE, DiagnosticsChatMetrics.classify(HttpException("t", 400)))
        assertEquals(ErrorCode.API_BAD_RESPONSE, DiagnosticsChatMetrics.classify(HttpException("t", 404)))
    }

    @Test
    fun `status is found through the cause chain`() {
        val wrapped = RuntimeException("outer", IllegalStateException("mid", HttpFailureException(IOException("boom"), 429)))
        assertEquals(ErrorCode.API_RATE_LIMITED, DiagnosticsChatMetrics.classify(wrapped))
    }

    @Test
    fun `pure io failures separate timeout from network`() {
        assertEquals(ErrorCode.API_TIMEOUT, DiagnosticsChatMetrics.classify(SocketTimeoutException("slow")))
        assertEquals(ErrorCode.API_NETWORK, DiagnosticsChatMetrics.classify(UnknownHostException("dns")))
        assertEquals(ErrorCode.API_NETWORK, DiagnosticsChatMetrics.classify(IOException("reset")))
        assertEquals(ErrorCode.API_BAD_RESPONSE, DiagnosticsChatMetrics.classify(SerializationException("bad json")))
    }

    @Test
    fun `unknown and oom are not misreported as network errors`() {
        assertEquals(ErrorCode.UNKNOWN_CLASSIFIED, DiagnosticsChatMetrics.classify(IllegalStateException("?")))
        assertEquals(ErrorCode.OOM, DiagnosticsChatMetrics.classify(OutOfMemoryError("large image")))
    }

    @Test
    fun `oom is recorded as its own code without pretending to be an api failure`() {
        DiagnosticsChatMetrics.recordOom()
        assertEquals(1L, errorCount(ErrorCode.OOM.wire))
        // OOM 不经过 provider，不能算进 API 失败率
        assertEquals(null, metric(MetricId.API_ERROR_COUNT.wire))
    }

    @Test
    fun `page load records elapsed time and loaded message count`() {
        DiagnosticsChatMetrics.recordPageLoad(elapsedMs = 120, messageCount = 120)
        DiagnosticsChatMetrics.recordPageLoad(elapsedMs = -1, messageCount = 5)
        DiagnosticsChatMetrics.recordPageLoad(elapsedMs = 10, messageCount = 0)

        val page = metric(MetricId.CHAT_PAGE_LOAD_MS.wire)!!
        assertEquals(2L, page.getLong("count"))
        assertEquals(130L, page.getLong("sum"))

        // 条数只记成功加载出的节点数：负数时间与 0 条都不进这条指标
        val messages = metric(MetricId.CHAT_MESSAGES_BUCKET.wire)!!
        assertEquals(1L, messages.getLong("count"))
        assertEquals(120L, messages.getLong("sum"))
    }

    @Test
    fun `db query ignores negative elapsed`() {
        DiagnosticsChatMetrics.recordDbQuery(-5)
        assertEquals(null, metric(MetricId.DB_QUERY_MS.wire))
        DiagnosticsChatMetrics.recordDbQuery(37)
        assertEquals(37L, metric(MetricId.DB_QUERY_MS.wire)?.getLong("sum"))
    }

    private fun snapshot() = DiagnosticsMetrics.snapshot(
        appVersion = "2.1.0",
        sdkMajor = 35,
        abi = "arm64-v8a",
        deviceTier = 2,
    )

    private fun metric(id: String) = run {
        val metrics = snapshot().getJSONArray("metrics")
        (0 until metrics.length())
            .map { metrics.getJSONObject(it) }
            .firstOrNull { it.getString("id") == id }
    }

    private fun errorCount(code: String) = run {
        val errors = snapshot().getJSONArray("errors")
        (0 until errors.length())
            .map { errors.getJSONObject(it) }
            .firstOrNull { it.getString("code") == code }
            ?.getLong("count")
    }
}
