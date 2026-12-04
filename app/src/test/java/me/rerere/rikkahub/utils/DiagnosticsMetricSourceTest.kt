package me.rerere.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #638 指标「谁在生产端写它」的源码级守门测试。
 *
 * 背景：同一份数据被两个采集点各记一遍时，count/sum 直接翻倍、p50/p95 变成两个不同
 * 采样率混合的结果，报表上看起来像「性能变差」，实际只是统计错了。历史上出现过四组：
 * 帧耗时/掉帧、堆/PSS、API 首 Token/生成速度、API 失败数——本测试把它们钉成一张
 * 显式清单，任何新增的重复写入点都会红。
 *
 * 扫描口径：
 * - 只扫 `src/main`（测试代码不算生产来源）；
 * - 排除指标定义文件 `DiagnosticsMetrics.kt` 自身；
 * - 跳过注释行，避免 KDoc 里提到某个 id 就被算成采集点。
 */
class DiagnosticsMetricSourceTest {

    private val sourceRoot: File = listOf(
        File("src/main/java"),
        File("app/src/main/java"),
        File("../app/src/main/java"),
    ).firstOrNull { it.isDirectory }
        ?: error("找不到 main 源码目录；当前目录=${File(".").absolutePath}")

    private fun productionOwners(metric: String): Set<String> {
        val pattern = Regex("MetricId\\.$metric\\b")
        return sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.name != "DiagnosticsMetrics.kt" }
            .filter { file ->
                file.readLines().any { line ->
                    val trimmed = line.trim()
                    val comment = trimmed.startsWith("//") ||
                        trimmed.startsWith("*") ||
                        trimmed.startsWith("/*")
                    !comment && pattern.containsMatchIn(line)
                }
            }
            .map { it.relativeTo(sourceRoot).invariantSeparatorsPath }
            .toSet()
    }

    /**
     * 每个指标的**唯一**生产写入点（少数指标按设计有两处互补来源，见 BG_WAKEUP_COUNT）。
     * 新增指标必须在这张表里登记，否则下面的枚举覆盖测试会失败。
     */
    private val expectedOwners: Map<String, Set<String>> = mapOf(
        "STARTUP_COLD_MS" to setOf("me/rerere/rikkahub/utils/Diagnostics.kt"),
        "STARTUP_WARM_MS" to setOf("me/rerere/rikkahub/utils/Diagnostics.kt"),
        "STARTUP_FIRST_FRAME_MS" to setOf("me/rerere/rikkahub/utils/Diagnostics.kt"),
        "FRAME_TIME_MS" to setOf("me/rerere/rikkahub/utils/DiagnosticsRuntimeMetrics.kt"),
        "JANK_COUNT" to setOf("me/rerere/rikkahub/utils/DiagnosticsRuntimeMetrics.kt"),
        // ANR 只能靠主线程回调迟到猜，系统不给应用侧可靠回调；这是它唯一的来源
        "ANR_COUNT" to setOf("me/rerere/rikkahub/utils/FrameAndMemoryMonitor.kt"),
        "CRASH_COUNT" to setOf("me/rerere/rikkahub/utils/Diagnostics.kt"),
        "HEAP_JAVA_KB" to setOf("me/rerere/rikkahub/utils/DiagnosticsRuntimeMetrics.kt"),
        "HEAP_NATIVE_KB" to setOf("me/rerere/rikkahub/utils/DiagnosticsRuntimeMetrics.kt"),
        "PSS_KB" to setOf("me/rerere/rikkahub/utils/DiagnosticsRuntimeMetrics.kt"),
        "CPU_TIME_MS" to setOf("me/rerere/rikkahub/utils/DiagnosticsRuntimeMetrics.kt"),
        // 两处互补、互不重叠：前台服务启动（RuntimeMetrics）与记忆整理 Worker（HistoryMemoryWorker）
        "BG_WAKEUP_COUNT" to setOf(
            "me/rerere/rikkahub/utils/DiagnosticsRuntimeMetrics.kt",
            "me/rerere/rikkahub/data/ai/memory/HistoryMemoryWorker.kt",
        ),
        "API_FIRST_TOKEN_MS" to setOf("me/rerere/rikkahub/utils/DiagnosticsChatMetrics.kt"),
        "API_GEN_SPEED_TPS" to setOf("me/rerere/rikkahub/utils/DiagnosticsChatMetrics.kt"),
        "API_TIMEOUT_COUNT" to setOf("me/rerere/rikkahub/utils/DiagnosticsChatMetrics.kt"),
        "API_ERROR_COUNT" to setOf("me/rerere/rikkahub/utils/DiagnosticsChatMetrics.kt"),
        "TOKENS_INPUT" to setOf("me/rerere/rikkahub/data/ai/UsageRecorder.kt"),
        "TOKENS_OUTPUT" to setOf("me/rerere/rikkahub/data/ai/UsageRecorder.kt"),
        "TOKENS_CACHE_READ" to setOf("me/rerere/rikkahub/data/ai/UsageRecorder.kt"),
        "TOKENS_CACHE_WRITE" to setOf("me/rerere/rikkahub/data/ai/UsageRecorder.kt"),
        "MEMORY_RECALL_MS" to setOf("me/rerere/rikkahub/data/ai/ChatRequestFactory.kt"),
        "MEMORY_RECALL_CANDIDATES" to setOf("me/rerere/rikkahub/data/ai/ChatRequestFactory.kt"),
        "MEMORY_RECALL_INJECTED_TOKENS" to setOf("me/rerere/rikkahub/data/ai/ChatRequestFactory.kt"),
        "MEMORY_CACHE_HIT" to setOf("me/rerere/rikkahub/data/ai/ChatRequestFactory.kt"),
        "MEMORY_CACHE_MISS" to setOf("me/rerere/rikkahub/data/ai/ChatRequestFactory.kt"),
        "CHAT_MESSAGES_BUCKET" to setOf("me/rerere/rikkahub/utils/DiagnosticsChatMetrics.kt"),
        "CHAT_PAGE_LOAD_MS" to setOf("me/rerere/rikkahub/utils/DiagnosticsChatMetrics.kt"),
        "IMAGE_DECODE_MS" to setOf("me/rerere/rikkahub/data/files/FileUtils.kt"),
        "DB_QUERY_MS" to setOf("me/rerere/rikkahub/utils/DiagnosticsChatMetrics.kt"),
        "DB_MIGRATION_MS" to setOf("me/rerere/rikkahub/data/db/AppDatabaseFactory.kt"),
        "BACKUP_MS" to setOf("me/rerere/rikkahub/data/sync/BackupManager.kt"),
        "RESTORE_MS" to setOf("me/rerere/rikkahub/ui/pages/backup/BackupVM.kt"),
        "TOOL_EXEC_SUCCESS" to setOf("me/rerere/rikkahub/utils/DiagnosticsChatMetrics.kt"),
        "TOOL_EXEC_FAILURE" to setOf("me/rerere/rikkahub/utils/DiagnosticsChatMetrics.kt"),
        "UPDATE_INSTALL_RESULT" to setOf("me/rerere/rikkahub/utils/UpdateInstaller.kt"),
        // 本轮接线的两个指标：都只有一个生产写入点
        "MARKDOWN_RENDER_MS" to setOf("me/rerere/rikkahub/utils/MarkdownRenderTiming.kt"),
        "FEATURE_USE_COUNT" to setOf("me/rerere/rikkahub/utils/FeatureUsageRecorder.kt"),
    )

    @Test
    fun `every metric has exactly the reviewed production write sites`() {
        val mismatched = DiagnosticsMetrics.MetricId.entries
            .mapNotNull { id ->
                val actual = productionOwners(id.name)
                val expected = expectedOwners[id.name] ?: return@mapNotNull "${id.name}: 未登记在清单里"
                if (actual == expected) {
                    null
                } else {
                    "${id.name}: 期望 $expected，实际 $actual"
                }
            }
        assertTrue("指标生产来源与审查清单不一致：\n${mismatched.joinToString("\n")}", mismatched.isEmpty())
    }

    @Test
    fun `metric list and review table stay in sync`() {
        assertEquals(
            "新增/删除 MetricId 时必须同步更新生产来源清单（服务端白名单也要一起改）",
            DiagnosticsMetrics.MetricId.entries.map { it.name }.toSet(),
            expectedOwners.keys,
        )
    }

    @Test
    fun `no metric is written from a test or comment line`() {
        // 反向验证扫描口径本身：注释里的 [MetricId.ANR_COUNT] 不算来源
        val owners = productionOwners("ANR_COUNT")
        assertTrue("ANR_COUNT 应当只有 FrameAndMemoryMonitor 一个来源", owners.size == 1)
        assertTrue(owners.single().endsWith("FrameAndMemoryMonitor.kt"))
    }

    /**
     * 去重后的硬约束：这组指标**必须恰好一个**生产写入点，且不能是零个。
     *
     * 名单比对只能证明"和当前认知一致"；这条断言证明"不会再被加回来"，
     * 也不会因为删过头变成没有来源的报告空指标。
     */
    @Test
    fun `deduplicated metrics keep exactly one production write site`() {
        val deduplicated = listOf(
            "FRAME_TIME_MS",
            "JANK_COUNT",
            "HEAP_JAVA_KB",
            "HEAP_NATIVE_KB",
            "PSS_KB",
            "API_FIRST_TOKEN_MS",
            "API_GEN_SPEED_TPS",
            "API_ERROR_COUNT",
            "API_TIMEOUT_COUNT",
            "TOOL_EXEC_SUCCESS",
            "TOOL_EXEC_FAILURE",
            "CHAT_PAGE_LOAD_MS",
        )
        val problems = deduplicated.mapNotNull { metric ->
            val owners = productionOwners(metric)
            when {
                owners.isEmpty() -> "$metric 没有任何生产写入点（会变成永远为 0 的空指标）"
                owners.size > 1 -> "$metric 又出现了多个写入点：$owners"
                else -> null
            }
        }
        assertTrue("去重后必须恰好一个来源：\n${problems.joinToString("\n")}", problems.isEmpty())
    }

    @Test
    fun `deduplicated metrics are owned by the expected module`() {
        assertEquals(
            setOf("me/rerere/rikkahub/utils/DiagnosticsChatMetrics.kt"),
            productionOwners("API_FIRST_TOKEN_MS"),
        )
        assertEquals(
            setOf("me/rerere/rikkahub/utils/DiagnosticsRuntimeMetrics.kt"),
            productionOwners("PSS_KB"),
        )
        assertEquals(
            setOf("me/rerere/rikkahub/utils/DiagnosticsRuntimeMetrics.kt"),
            productionOwners("FRAME_TIME_MS"),
        )
    }

    @Test
    fun `newly wired metrics have exactly one production write site`() {
        assertEquals(
            "markdown_render_ms 只能由 MarkdownRenderTiming 写，不能改回「包一层 Composition」",
            setOf("me/rerere/rikkahub/utils/MarkdownRenderTiming.kt"),
            productionOwners("MARKDOWN_RENDER_MS"),
        )
        assertEquals(
            "feature_use_count 只能由 FeatureUsageRecorder 写，调用点只调它的 record()",
            setOf("me/rerere/rikkahub/utils/FeatureUsageRecorder.kt"),
            productionOwners("FEATURE_USE_COUNT"),
        )
    }
}

/**
 * `markdown_render_ms` 的口径测试：关闭时零开销、只有完成布局才记、同一份文档只记一次。
 */
class MarkdownRenderTimingTest {
    @org.junit.Before
    fun setUp() {
        DiagnosticsMetrics.setCollectionEnabled(true)
        MarkdownRenderTiming.resetRecentTokens()
    }

    @org.junit.After
    fun tearDown() {
        DiagnosticsMetrics.setCollectionEnabled(false)
        MarkdownRenderTiming.resetRecentTokens()
    }

    @Test
    fun `collection off means the clock is never read`() {
        var clockReads = 0
        val token = MarkdownRenderTiming.begin(
            charCount = 4_000,
            collecting = false,
            nowNanos = { clockReads++; 1_000_000_000L },
        )
        assertEquals(MarkdownRenderTiming.NO_TOKEN, token)
        assertEquals("关闭诊断时必须连时钟都不读（零开销）", 0, clockReads)
    }

    @Test
    fun `only documents inside the measurement window are timed`() {
        assertTrue(MarkdownRenderTiming.shouldMeasure(1_000))
        assertTrue(!MarkdownRenderTiming.shouldMeasure(MarkdownRenderTiming.MIN_CHARS - 1))
        assertTrue(!MarkdownRenderTiming.shouldMeasure(MarkdownRenderTiming.MAX_CHARS + 1))
        assertEquals(
            MarkdownRenderTiming.NO_TOKEN,
            MarkdownRenderTiming.begin(charCount = 10, collecting = true, nowNanos = { 1L }),
        )
    }

    @Test
    fun `same render is recorded once no matter how many layout callbacks fire`() {
        val token = MarkdownRenderTiming.begin(charCount = 4_000, collecting = true, nowNanos = { 1_000_000_000L })
        assertTrue(MarkdownRenderTiming.finish(token, contentHash = 42) { 1_040_000_000L })
        assertTrue("重复回调不能再记一次", !MarkdownRenderTiming.finish(token, contentHash = 42) { 1_200_000_000L })


        val payload = DiagnosticsMetrics.snapshot("2.1.0", 34, "arm64-v8a", 2, "2026-12-04")
        val entry = payload.getJSONArray("metrics").let { arr ->
            (0 until arr.length()).map { arr.getJSONObject(it) }.first { it.getString("id") == "markdown_render_ms" }
        }
        assertEquals(1L, entry.getLong("count"))
        assertEquals(40L, entry.getLong("sum"))
    }

    @Test
    fun `two documents starting at the same instant are both recorded`() {
        val token = MarkdownRenderTiming.begin(charCount = 4_000, collecting = true, nowNanos = { 1_000_000_000L })
        assertTrue(MarkdownRenderTiming.finish(token, contentHash = 42) { 1_010_000_000L })
        assertTrue(
            "去重键必须包含内容 hash：起点相同但文档不同，不能被吞掉一个",
            MarkdownRenderTiming.finish(token, contentHash = 43) { 1_020_000_000L },
        )
        val entry = DiagnosticsMetrics.snapshot("2.1.0", 34, "arm64-v8a", 2, "2026-12-04")
            .getJSONArray("metrics")
            .let { arr -> (0 until arr.length()).map { arr.getJSONObject(it) }.first { it.getString("id") == "markdown_render_ms" } }
        assertEquals(2L, entry.getLong("count"))
    }

    @Test
    fun `collection turned off mid render drops the sample and clears pending data`() {
        val token = MarkdownRenderTiming.begin(charCount = 4_000, collecting = true, nowNanos = { 5_000_000_000L })
        DiagnosticsMetrics.setCollectionEnabled(false)
        assertTrue(!MarkdownRenderTiming.finish(token, contentHash = 7) { 5_010_000_000L })
        assertTrue("关闭后不能留下任何待上传样本", !DiagnosticsMetrics.hasData())
    }

    @Test
    fun `markdown sample carries no document content`() {
        val token = MarkdownRenderTiming.begin(charCount = 4_000, collecting = true, nowNanos = { 1L })
        MarkdownRenderTiming.finish(token, contentHash = 9) { 21L }
        val payload = DiagnosticsMetrics.snapshot("2.1.0", 34, "arm64-v8a", 2, "2026-12-04").toString()
        assertTrue(payload.contains("markdown_render_ms"))
        assertEquals(
            "载荷只能有耗时数字，不能出现正文/标题字段",
            setOf("schema", "app_version", "sdk_major", "abi", "device_tier", "window_start", "window_end", "metrics", "errors"),
            DiagnosticsMetrics.snapshot("2.1.0", 34, "arm64-v8a", 2, "2026-12-04").keys().asSequence().toSet(),
        )
    }
}

/**
 * `feature_use_count` 的口径测试：固定枚举、关闭即停、不夹带任何用户配置。
 */
class FeatureUsageRecorderTest {
    @org.junit.Before
    fun setUp() {
        DiagnosticsMetrics.setCollectionEnabled(true)
        DiagnosticsMetrics.clear()
    }

    @org.junit.After
    fun tearDown() {
        DiagnosticsMetrics.setCollectionEnabled(false)
    }

    @Test
    fun `feature ids are a fixed whitelist without implementation details`() {
        val wires = FeatureUsageRecorder.FeatureUse.wireValues()
        assertEquals(
            "功能分类改动必须是有意为之：新增分类要同步服务端白名单与文档",
            setOf(
                "voice_input", "image_generation", "web_search", "mcp_tool",
                "skill_use", "export", "tts", "translation",
            ),
            wires,
        )
        wires.forEach { wire ->
            assertTrue("分类必须是固定短标识，不能是自由文本：$wire", Regex("^[a-z_]{3,24}$").matches(wire))
        }
    }

    @Test
    fun `recording counts one use and nothing else`() {
        FeatureUsageRecorder.record(FeatureUsageRecorder.FeatureUse.SKILL_USE)
        FeatureUsageRecorder.record(FeatureUsageRecorder.FeatureUse.MCP_TOOL)

        val entry = DiagnosticsMetrics.snapshot("2.1.0", 34, "arm64-v8a", 2, "2026-12-04")
            .getJSONArray("metrics")
            .let { arr -> (0 until arr.length()).map { arr.getJSONObject(it) }.first { it.getString("id") == "feature_use_count" } }
        assertEquals(2L, entry.getLong("count"))
        assertEquals("计数类指标不该假装有分位数", 0L, entry.getLong("p50"))
    }

    @Test
    fun `switching collection off stops counting immediately`() {
        FeatureUsageRecorder.record(FeatureUsageRecorder.FeatureUse.EXPORT)
        DiagnosticsMetrics.setCollectionEnabled(false)
        FeatureUsageRecorder.record(FeatureUsageRecorder.FeatureUse.EXPORT)
        FeatureUsageRecorder.record(FeatureUsageRecorder.FeatureUse.WEB_SEARCH)
        assertTrue("关闭后不再累加，也不能留下待上传样本", !DiagnosticsMetrics.hasData())
    }
}
