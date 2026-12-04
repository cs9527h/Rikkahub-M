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
    fun `cancellation is never counted as an api failure`() {
        assertEquals(ErrorCode.UNKNOWN_CLASSIFIED, DiagnosticsChatMetrics.classify(CancellationException("stop")))
        DiagnosticsChatMetrics.recordApiFailure(CancellationException("stop"))
        assertEquals(null, metric(MetricId.API_ERROR_COUNT.wire))
        assertEquals(null, errorCount(ErrorCode.UNKNOWN_CLASSIFIED.wire))
    }

    @Test
    fun `timeout failures bump both the timeout counter and the error code`() {
        DiagnosticsChatMetrics.recordApiFailure(SocketTimeoutException("slow"))
        assertEquals(1L, metric(MetricId.API_ERROR_COUNT.wire)?.getLong("count"))
        assertEquals(1L, metric(MetricId.API_TIMEOUT_COUNT.wire)?.getLong("count"))
        assertEquals(1L, errorCount(ErrorCode.API_TIMEOUT.wire))

        // 非超时失败只记总失败数，不应该污染超时计数
        DiagnosticsChatMetrics.recordApiFailure(HttpException("auth", 401))
        assertEquals(2L, metric(MetricId.API_ERROR_COUNT.wire)?.getLong("count"))
        assertEquals(1L, metric(MetricId.API_TIMEOUT_COUNT.wire)?.getLong("count"))
        assertEquals(1L, errorCount(ErrorCode.API_AUTH.wire))
    }

    @Test
    fun `first token rejects negative latency and keeps the value as milliseconds`() {
        DiagnosticsChatMetrics.recordFirstToken(-5)
        assertEquals(null, metric(MetricId.API_FIRST_TOKEN_MS.wire))

        DiagnosticsChatMetrics.recordFirstToken(320)
        val entry = metric(MetricId.API_FIRST_TOKEN_MS.wire)!!
        assertEquals(1L, entry.getLong("count"))
        assertEquals(320L, entry.getLong("sum"))
        assertEquals(320L, entry.getLong("max"))
    }

    @Test
    fun `generation speed needs both tokens and elapsed time`() {
        DiagnosticsChatMetrics.recordGenerationSpeed(outputTokens = 0, elapsedMs = 1_000)
        DiagnosticsChatMetrics.recordGenerationSpeed(outputTokens = 100, elapsedMs = 0)
        assertEquals(null, metric(MetricId.API_GEN_SPEED_TPS.wire))

        DiagnosticsChatMetrics.recordGenerationSpeed(outputTokens = 120, elapsedMs = 2_000)
        assertEquals(60L, metric(MetricId.API_GEN_SPEED_TPS.wire)?.getLong("sum"))
    }

    @Test
    fun `tool outcomes are counted on both sides`() {
        DiagnosticsChatMetrics.recordToolExecuted(true)
        DiagnosticsChatMetrics.recordToolExecuted(true)
        DiagnosticsChatMetrics.recordToolExecuted(false)
        assertEquals(2L, metric(MetricId.TOOL_EXEC_SUCCESS.wire)?.getLong("count"))
        assertEquals(1L, metric(MetricId.TOOL_EXEC_FAILURE.wire)?.getLong("count"))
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
