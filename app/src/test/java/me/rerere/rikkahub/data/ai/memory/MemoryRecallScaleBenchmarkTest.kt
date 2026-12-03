package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.roundToInt

/**
 * RM-033 / RM-038 大规模记忆库检索性能与内存基准。
 *
 * 覆盖 100 / 1000 / 10000 条三档规模，每档记录：
 * - 引擎打分排序耗时 p50/p95（毫秒，纯内存检索路径，重复采样）；
 * - 仓库分页检索一次的墙钟耗时与被扫描记忆数；
 * - 构建语料后的堆占用差值（MB，JVM 观测值，非伪造数字）。
 *
 * 结果写入 `build/reports/memory-recall/scale-benchmark.json`，由 CI 产物收集。
 * 本机无 Android SDK，这里全部是纯 JVM 单测度量。
 */
class MemoryRecallScaleBenchmarkTest {

    private companion object {
        const val REPORT_DIR = "build/reports/memory-recall"
        val SIZES = listOf(100, 1_000, 10_000)
        val TOPICS = listOf(
            "露营炉具", "帐篷搭建", "手冲咖啡", "煮茶", "补胎", "链条保养",
            "擦玻璃", "洗地毯", "猫砂", "遛狗", "番茄盆栽", "香草晾晒", "书架", "线缆收纳",
        )
    }

    private data class SizeResult(
        val size: Int,
        val considered: Int,
        val engineLatencyP50Ms: Double,
        val engineLatencyP95Ms: Double,
        val repositoryLatencyMs: Double,
        val corpusHeapMb: Double,
    )

    @Test
    fun `scale benchmark records latency and heap at 100 1000 10000`() = runBlocking {
        val results = SIZES.map { size -> benchmark(size) }
        results.forEach { result ->
            println(
                "RM-SCALE size=${result.size} considered=${result.considered} " +
                    "engine p50=${result.engineLatencyP50Ms}ms p95=${result.engineLatencyP95Ms}ms " +
                    "repo=${result.repositoryLatencyMs}ms heap=${result.corpusHeapMb}MB",
            )
            assertEquals("召回必须扫完整库", result.size, result.considered)
            assertTrue("引擎耗时必须为非负值", result.engineLatencyP50Ms >= 0 && result.engineLatencyP95Ms >= 0)
            assertTrue("仓库耗时必须为非负值", result.repositoryLatencyMs >= 0)
            assertTrue("堆占用必须为非负值", result.corpusHeapMb >= 0)
        }
        writeReport(results)
    }

    private suspend fun benchmark(size: Int): SizeResult {
        val dao = FakeMemoryDAO()
        val repository = MemoryRepository(dao)
        val runtime = Runtime.getRuntime()
        System.gc()
        val heapBefore = runtime.totalMemory() - runtime.freeMemory()

        val entities = (0 until size).map { i ->
            MemoryFileEntity(
                assistantId = "scale-bench",
                path = "/topics/mem-$i.md",
                content = "---\ntitle: 记录 $i\n---\n\n- [stated] 第 $i 条记录，主题词 ${TOPICS[i % TOPICS.size]}，备注编号 $i。",
                updatedAt = 1_700_000_000_000L,
            )
        }
        dao.upsertFiles(entities)
        val heapAfter = runtime.totalMemory() - runtime.freeMemory()

        val queries = listOf("露营炉具怎么用", "番茄盆栽怎么搭支架", "线缆怎么收纳")
        // 引擎打分排序路径：重复采样取 p50/p95。
        val corpus = entities.map { me.rerere.rikkahub.data.model.MemoryFile(it.path, it.content, it.updatedAt) }
        val engineSamples = ArrayList<Double>(queries.size * 3)
        repeat(3) {
            for (query in queries) {
                val start = System.nanoTime()
                MemoryRecallEngine.rank(corpus, MemoryRecallEngine.analyze(query), limit = 5)
                engineSamples += (System.nanoTime() - start) / 1_000_000.0
            }
        }
        engineSamples.sort()

        // 仓库分页检索路径：跑一次，记录墙钟与扫描数。
        val repoStart = System.nanoTime()
        val recall = repository.searchRecallWithDiagnostics("scale-bench", queries.first(), limit = 5)
        val repoLatency = (System.nanoTime() - repoStart) / 1_000_000.0

        return SizeResult(
            size = size,
            considered = recall.considered,
            engineLatencyP50Ms = percentile(engineSamples, 0.50),
            engineLatencyP95Ms = percentile(engineSamples, 0.95),
            repositoryLatencyMs = repoLatency,
            corpusHeapMb = (heapAfter - heapBefore) / 1_048_576.0,
        )
    }

    private fun percentile(sorted: List<Double>, quantile: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val index = (quantile * (sorted.size - 1)).roundToInt().coerceIn(0, sorted.size - 1)
        return sorted[index]
    }

    private fun writeReport(results: List<SizeResult>) {
        val dir = File(REPORT_DIR).apply { mkdirs() }
        val json = buildString {
            appendLine("{")
            appendLine("  \"kind\": \"recall-scale-benchmark\",")
            appendLine("  \"note\": \"纯 JVM 单测度量；引擎耗时为打分排序墙钟毫秒，仓库耗时为分页检索一次墙钟，堆为构建语料前后观测差值\",")
            appendLine("  \"sizes\": [")
            append(results.joinToString(",\n") { result ->
                """    {
      "size": ${result.size},
      "considered": ${result.considered},
      "engineLatencyP50Ms": ${num(result.engineLatencyP50Ms)},
      "engineLatencyP95Ms": ${num(result.engineLatencyP95Ms)},
      "repositoryLatencyMs": ${num(result.repositoryLatencyMs)},
      "corpusHeapMb": ${num(result.corpusHeapMb)}
    }"""
            })
            appendLine()
            appendLine("  ]")
            appendLine("}")
        }
        File(dir, "scale-benchmark.json").writeText(json)
    }

    private fun num(value: Double): String = String.format(java.util.Locale.ROOT, "%.4f", value)
}
