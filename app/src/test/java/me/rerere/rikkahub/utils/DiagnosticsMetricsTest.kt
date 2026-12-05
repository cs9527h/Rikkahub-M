package me.rerere.rikkahub.utils

import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/**
 * #638 客户端白名单与聚合口径的契约测试。
 * 服务端 `telemetry-server/tests` 有同一份 id/错误码列表：两边任何一侧加字段，另一侧必须同步。
 */
class DiagnosticsMetricsTest {
    @Before
    fun setUp() {
        DiagnosticsMetrics.setCollectionEnabled(true)
    }

    @After
    fun tearDown() {
        DiagnosticsMetrics.setCollectionEnabled(false)
    }

    @Test
    fun `snapshot never exceeds the server contract`() {
        val frame = DiagnosticsMetrics.MetricId.FRAME_TIME_MS
        // 120Hz 设备跑一小时就是 43 万帧；不收敛的话 count 超过服务端上限，整批 400。
        repeat(150_000) { DiagnosticsMetrics.record(frame, 8) }
        val snapshot = DiagnosticsMetrics.snapshot(
            appVersion = "2.1.1",
            sdkMajor = 33,
            abi = "arm64-v8a",
            deviceTier = 2,
            day = "2026-12-05",
        )
        val metrics = snapshot.getJSONArray("metrics")
        assertTrue("必须至少上报一项", metrics.length() >= 1)
        for (index in 0 until metrics.length()) {
            val item = metrics.getJSONObject(index)
            val count = item.getLong("count")
            val sum = item.getLong("sum")
            val p50 = item.getLong("p50")
            val p95 = item.getLong("p95")
            val max = item.getLong("max")
            assertTrue("count 超出服务端上限", count <= 100_000L)
            assertTrue("sum 超出一天毫秒", sum <= 86_400_000L)
            assertTrue("分位数顺序必须 p50<=p95<=max", p50 <= p95 && p95 <= max)
            assertTrue("p95 不能大于 sum", p95 <= sum)
            assertTrue("max 不能超过一天毫秒", max <= 86_400_000L)
        }
    }

    @Test
    fun `error counts are capped like metrics`() {
        repeat(120_000) { DiagnosticsMetrics.recordError(DiagnosticsMetrics.ErrorCode.API_TIMEOUT) }
        val snapshot = DiagnosticsMetrics.snapshot("2.1.1", 33, "arm64-v8a", 2, "2026-12-05")
        val errors = snapshot.getJSONArray("errors")
        assertEquals(1, errors.length())
        assertTrue(errors.getJSONObject(0).getLong("count") <= 100_000L)
    }

    @Test
    fun `disabled collection clears pending samples and rejects new ones`() {
        val latency = DiagnosticsMetrics.MetricId.STARTUP_COLD_MS
        DiagnosticsMetrics.record(latency, 10)
        assertTrue(DiagnosticsMetrics.hasData())

        DiagnosticsMetrics.setCollectionEnabled(false)
        DiagnosticsMetrics.record(latency, 20)
        DiagnosticsMetrics.recordSampled(latency, 30, every = 1)
        DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.TOKENS_INPUT, 40)
        DiagnosticsMetrics.recordError(DiagnosticsMetrics.ErrorCode.API_TIMEOUT)
        assertTrue(!DiagnosticsMetrics.hasData())

        DiagnosticsMetrics.setCollectionEnabled(true)
        DiagnosticsMetrics.record(latency, 50)
        assertEquals(1, metricCount())
        assertEquals(50L, metricEntry(latency.wire).getLong("sum"))
    }

    @Test
    fun `snapshot carries only whitelisted ids and no free text fields`() {
        DiagnosticsMetrics.record(DiagnosticsMetrics.MetricId.STARTUP_COLD_MS, 420)
        DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.TOKENS_INPUT, 128)
        DiagnosticsMetrics.recordError(DiagnosticsMetrics.ErrorCode.API_TIMEOUT, 2)

        val payload = DiagnosticsMetrics.snapshot("2.1.0", 34, "arm64-v8a", 2, "2026-12-04")
        val keys = payload.keys().asSequence().toSet()

        assertEquals(
            setOf(
                "schema", "app_version", "sdk_major", "abi", "device_tier",
                "window_start", "window_end", "metrics", "errors",
            ),
            keys,
        )
        assertEquals("rm-diag-1", payload.getString("schema"))
        // 隐私红线：不得出现安装标识 / 机型 / 语言 / 路径类字段
        listOf("install_id", "device_id", "model", "manufacturer", "locale", "path", "sdk").forEach {
            assertTrue("payload 不应含 $it", it !in keys)
        }
        val allowed = DiagnosticsMetrics.MetricId.entries.map { it.wire }.toSet()
        val metrics = payload.getJSONArray("metrics")
        for (i in 0 until metrics.length()) {
            assertTrue(metrics.getJSONObject(i).getString("id") in allowed)
        }
    }

    @Test
    fun `latency percentiles come from bounded buckets and stay ordered`() {
        repeat(90) { DiagnosticsMetrics.record(DiagnosticsMetrics.MetricId.API_FIRST_TOKEN_MS, 120) }
        repeat(10) { DiagnosticsMetrics.record(DiagnosticsMetrics.MetricId.API_FIRST_TOKEN_MS, 2000) }

        val entry = metricEntry("api_first_token_ms")
        assertEquals(100L, entry.getLong("count"))
        assertEquals(30_800L, entry.getLong("sum"))
        // 120ms 落在 (100,200] 桶 → p50 取桶上界 200；2000ms 落在 (1600,3200]
        assertEquals(200L, entry.getLong("p50"))
        assertEquals(2000L, entry.getLong("p95")) // 桶上界 3200 被 max 夹到 2000
        assertEquals(2000L, entry.getLong("max"))
        assertTrue(entry.getLong("p50") <= entry.getLong("p95"))
        assertTrue(entry.getLong("p95") <= entry.getLong("max"))
    }

    @Test
    fun `counter metrics report count and sum without pretending to have percentiles`() {
        DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.TOKENS_OUTPUT, 64)
        DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.TOKENS_OUTPUT, 36)

        val entry = metricEntry("tokens_output")
        // 计数类指标的 count 就是累计次数/累计 token（不是“调用了几次”），sum 与 count 同值
        assertEquals(100L, entry.getLong("count"))
        assertEquals(100L, entry.getLong("sum"))
        assertEquals(0L, entry.getLong("p50"))
        assertEquals(0L, entry.getLong("p95"))
    }

    @Test
    fun `values are clamped and clear drops the queue`() {
        DiagnosticsMetrics.record(DiagnosticsMetrics.MetricId.FRAME_TIME_MS, -5)
        assertEquals(0, metricCount())

        DiagnosticsMetrics.record(DiagnosticsMetrics.MetricId.FRAME_TIME_MS, Long.MAX_VALUE)
        assertEquals(86_400_000L, metricEntry("frame_time_ms").getLong("max"))

        assertTrue(DiagnosticsMetrics.hasData())
        DiagnosticsMetrics.clear()
        assertTrue(!DiagnosticsMetrics.hasData())
    }

    @Test
    fun `abi and device tier are coarsened instead of echoing raw values`() {
        val payload = DiagnosticsMetrics.snapshot("2.1.0", 34, "riscv64", 9, "2026-12-04")
        assertEquals("unknown", payload.getString("abi"))
        assertEquals(3, payload.getInt("device_tier"))
    }

    @Test
    fun `sampling throttles high frequency frame metric`() {
        repeat(59) { DiagnosticsMetrics.recordSampled(DiagnosticsMetrics.MetricId.FRAME_TIME_MS, 16, every = 60) }
        assertEquals(0, metricCount())
        DiagnosticsMetrics.recordSampled(DiagnosticsMetrics.MetricId.FRAME_TIME_MS, 16, every = 60)
        assertEquals(1, metricCount())
    }

    @Test
    fun `utc day boundary is stable regardless of default timezone`() {
        val instant = Instant.parse("2026-12-04T23:30:00Z")
        assertEquals(
            instant.atZone(ZoneOffset.UTC).toLocalDate().toString(),
            DiagnosticsMetrics.utcDay(instant.toEpochMilli()),
        )
    }

    @Test
    fun `crash fingerprint keeps symbols but drops paths and line numbers`() {
        val traceA = """
            java.lang.illegalstate.bad
                    at me.rerere.rikkahub.ChatService.run(ChatService.kt:120)
                    at me.rerere.rikkahub.Repo.load(Repo.kt:45)
                    at kotlinx.coroutines.DispatchedTask.run(DispatchedTask.kt:1)
        """.trimIndent()
        val traceB = """
            java.lang.illegalstate.bad
                    at me.rerere.rikkahub.ChatService.run(ChatService.kt:333)
                    at me.rerere.rikkahub.Repo.load(Repo.kt:9)
                    at kotlinx.coroutines.DispatchedTask.run(DispatchedTask.kt:2)
        """.trimIndent()

        assertEquals(crashFingerprint(traceA), crashFingerprint(traceB))
        assertEquals("none", crashFingerprint("no frames here"))
        assertTrue(crashFingerprint(traceA).length == 16)
        assertEquals(DiagnosticsMetrics.ErrorCode.CRASH_JAVA, classifyCrash(traceA))
        assertEquals(
            DiagnosticsMetrics.ErrorCode.OOM,
            classifyCrash("java.lang.OutOfMemoryError"),
        )
    }

    private fun metricEntry(wire: String): JSONObject {
        val metrics = DiagnosticsMetrics.snapshot("2.1.0", 34, "arm64-v8a", 2, "2026-12-04")
            .getJSONArray("metrics")
        for (i in 0 until metrics.length()) {
            val entry = metrics.getJSONObject(i)
            if (entry.getString("id") == wire) return entry
        }
        throw AssertionError("missing metric $wire")
    }

    private fun metricCount(): Int =
        DiagnosticsMetrics.snapshot("2.1.0", 34, "arm64-v8a", 2, "2026-12-04")
            .getJSONArray("metrics").length()
}
