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
    fun `token totals are clipped to the count ceiling so the batch is still accepted`() {
        // 一天 60 万 prompt token：count 是 token 总量，服务端按样本数设计的上限是 10 万。
        // 不裁剪就会整批 400（`字段 metrics.N.count 不合法`），把别的合法指标一起丢掉。
        DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.TOKENS_INPUT, 600_000)

        val entry = metricEntry("tokens_input")
        assertEquals(DiagnosticsMetrics.MAX_WIRE_COUNT, entry.getLong("count"))
        assertEquals(600_000L, entry.getLong("sum"))
        assertTrue(entry.getLong("count") <= DiagnosticsMetrics.MAX_WIRE_COUNT)
    }

    @Test
    fun `accumulated byte gauges are clipped to the sum ceiling`() {
        // PSS 每 5 分钟一次采样：300 × 420 000KB = 126 000 000，远超服务端的 sum 上限。
        repeat(300) { DiagnosticsMetrics.record(DiagnosticsMetrics.MetricId.PSS_KB, 420_000) }

        val entry = metricEntry("pss_kb")
        assertEquals(300L, entry.getLong("count"))
        assertEquals(DiagnosticsMetrics.MAX_WIRE_SUM, entry.getLong("sum"))
        assertEquals(420_000L, entry.getLong("max"))
    }

    @Test
    fun `clipped snapshot keeps the protocol invariants for every metric`() {
        repeat(300) { DiagnosticsMetrics.record(DiagnosticsMetrics.MetricId.PSS_KB, 420_000) }
        DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.TOKENS_OUTPUT, 900_000)
        repeat(40) { DiagnosticsMetrics.record(DiagnosticsMetrics.MetricId.API_FIRST_TOKEN_MS, 8_000) }

        val metrics = DiagnosticsMetrics.snapshot("2.1.0", 34, "arm64-v8a", 2, "2026-12-04")
            .getJSONArray("metrics")
        for (i in 0 until metrics.length()) {
            val entry = metrics.getJSONObject(i)
            val p50 = entry.getLong("p50")
            val p95 = entry.getLong("p95")
            val max = entry.getLong("max")
            val sum = entry.getLong("sum")
            val count = entry.getLong("count")
            assertTrue("p50<=p95 @$i", p50 <= p95)
            assertTrue("p95<=max @$i", p95 <= max)
            assertTrue("p95<=sum @$i", p95 <= sum)
            assertTrue("count>=1 @$i", count >= 1)
            assertTrue("count<=ceiling @$i", count <= DiagnosticsMetrics.MAX_WIRE_COUNT)
            assertTrue("sum<=ceiling @$i", sum <= DiagnosticsMetrics.MAX_WIRE_SUM)
            assertTrue("max<=ceiling @$i", max <= DiagnosticsMetrics.MAX_WIRE_MS)
        }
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
