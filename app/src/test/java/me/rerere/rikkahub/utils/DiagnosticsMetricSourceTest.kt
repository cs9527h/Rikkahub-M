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
        "CRASH_COUNT" to setOf("me/rerere/rikkahub/utils/CrashHandler.kt"),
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
        // 以下两项当前**没有**生产来源，明确留空而不是伪造数据
        "MARKDOWN_RENDER_MS" to emptySet(),
        "FEATURE_USE_COUNT" to emptySet(),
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
    fun `metrics without production data are explicitly empty`() {
        listOf("MARKDOWN_RENDER_MS", "FEATURE_USE_COUNT").forEach { metric ->
            assertTrue(
                "$metric 没有可靠采集点时必须留空，不能随便找个近似点凑数：${productionOwners(metric)}",
                productionOwners(metric).isEmpty(),
            )
        }
    }
}
