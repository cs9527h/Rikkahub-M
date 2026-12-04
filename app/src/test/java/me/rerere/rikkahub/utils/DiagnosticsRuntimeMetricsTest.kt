package me.rerere.rikkahub.utils

import me.rerere.rikkahub.utils.DiagnosticsMetrics.MetricId
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * #638 运行期采集点的口径测试：掉帧判定、CPU 差值、快照写入白名单指标。
 *
 * 这些用例只覆盖纯计算与聚合，不伪造设备数据；真实帧耗时与 PSS 仍需真机/模拟器采样。
 */
class DiagnosticsRuntimeMetricsTest {

    @Before
    fun setUp() {
        DiagnosticsMetrics.setCollectionEnabled(true)
    }

    @After
    fun tearDown() {
        DiagnosticsMetrics.setCollectionEnabled(false)
    }

    @Test
    fun `frame over two 60hz budgets counts as jank`() {
        assertFalse(DiagnosticsRuntimeMetrics.isJank(8_000_000))
        assertFalse(DiagnosticsRuntimeMetrics.isJank(16_000_000))
        assertFalse(DiagnosticsRuntimeMetrics.isJank(31_999_999))
        assertTrue(DiagnosticsRuntimeMetrics.isJank(DiagnosticsRuntimeMetrics.JANK_FRAME_NS))
        assertTrue(DiagnosticsRuntimeMetrics.isJank(120_000_000))
    }

    @Test
    fun `first sample has no cpu delta and later samples use the difference`() {
        val first = snapshot(cpuMs = 5_000)
        val second = snapshot(cpuMs = 5_750)

        assertNull(DiagnosticsRuntimeMetrics.cpuDeltaMs(first, null))
        assertEquals(750L, DiagnosticsRuntimeMetrics.cpuDeltaMs(second, first))
    }

    @Test
    fun `cpu time going backwards is clamped to zero instead of underflowing`() {
        // 读取失败或时钟异常时宁可记 0，也不要把负数塞进聚合器
        val previous = snapshot(cpuMs = 9_000)
        val current = snapshot(cpuMs = 1_000)
        assertEquals(0L, DiagnosticsRuntimeMetrics.cpuDeltaMs(current, previous))
    }

    @Test
    fun `snapshot records heap pss and cpu once each`() {
        val first = snapshot(javaKb = 64_000, nativeKb = 8_192, pssKb = 120_000, cpuMs = 1_000)
        val second = snapshot(javaKb = 65_000, nativeKb = 9_000, pssKb = 121_000, cpuMs = 1_400)

        DiagnosticsRuntimeMetrics.recordSnapshot(first, null)
        DiagnosticsRuntimeMetrics.recordSnapshot(second, first)

        val json = DiagnosticsMetrics.snapshot(appVersion = "2.1.0", sdkMajor = 35, abi = "arm64-v8a", deviceTier = 2)
        val heapJava = entry(json, MetricId.HEAP_JAVA_KB.wire)
        assertEquals(2L, heapJava.getLong("count"))
        assertEquals(129_000L, heapJava.getLong("sum"))
        assertEquals(65_000L, heapJava.getLong("max"))

        val pss = entry(json, MetricId.PSS_KB.wire)
        assertEquals(241_000L, pss.getLong("sum"))

        // 首次采样没有差值，因此只有第二次的 400ms
        val cpu = entry(json, MetricId.CPU_TIME_MS.wire)
        assertEquals(1L, cpu.getLong("count"))
        assertEquals(400L, cpu.getLong("sum"))
    }

    @Test
    fun `heap metrics are not advertised as latency percentiles`() {
        assertFalse(MetricId.HEAP_JAVA_KB.latency)
        assertFalse(MetricId.PSS_KB.latency)
        assertFalse(MetricId.CPU_TIME_MS.latency)
        assertTrue(MetricId.FRAME_TIME_MS.latency)
    }

    private fun snapshot(
        javaKb: Long = 1,
        nativeKb: Long = 1,
        pssKb: Long = 1,
        cpuMs: Long = 1,
    ) = DiagnosticsRuntimeMetrics.ProcessSnapshot(javaKb, nativeKb, pssKb, cpuMs)

    private fun entry(json: JSONObject, id: String): JSONObject {
        val metrics = json.getJSONArray("metrics")
        for (i in 0 until metrics.length()) {
            val item = metrics.getJSONObject(i)
            if (item.getString("id") == id) return item
        }
        throw AssertionError("metric $id missing from snapshot")
    }
}
