package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.dao.MemoryDAO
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
 * - 仓库分页检索的 p50/p95 与被扫描记忆数；
 * - 建立语料后的堆占用差值，以及检索前后 GC 后的堆差值（MiB）。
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
        val repositoryLatencyP50Ms: Double,
        val repositoryLatencyP95Ms: Double,
        val corpusHeapMb: Double,
        val retainedRecallHeapMb: Double,
    )

    @Test
    fun `scale benchmark records latency and heap at 100 1000 10000`() = runBlocking {
        val results = SIZES.map { size -> benchmark(size) }
        results.forEach { result ->
            println(
                "RM-SCALE size=${result.size} considered=${result.considered} " +
                    "engine p50=${result.engineLatencyP50Ms}ms p95=${result.engineLatencyP95Ms}ms " +
                    "repo p50=${result.repositoryLatencyP50Ms}ms p95=${result.repositoryLatencyP95Ms}ms " +
                    "corpusHeap=${result.corpusHeapMb}MiB retainedRecallHeap=${result.retainedRecallHeapMb}MiB",
            )
            assertEquals("召回必须扫完整库", result.size, result.considered)
            assertTrue("引擎耗时必须为非负值", result.engineLatencyP50Ms >= 0 && result.engineLatencyP95Ms >= 0)
            assertTrue("仓库耗时必须为非负值", result.repositoryLatencyP50Ms >= 0 && result.repositoryLatencyP95Ms >= 0)
            assertTrue("堆占用必须为非负值", result.corpusHeapMb >= 0)
        }
        writeReport(results)
    }

    private suspend fun benchmark(size: Int): SizeResult {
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
        val rows = entities.sortedBy { it.path }
        // Exercise the production keyset-paging contract without re-sorting every row per page in the test DAO.
        val dao = object : MemoryDAO by FakeMemoryDAO() {
            override suspend fun recallPage(assistantId: String, after: String): List<MemoryFileEntity> {
                val index = rows.binarySearchBy(after) { it.path }
                val start = if (index >= 0) index + 1 else -index - 1
                return rows.subList(start, minOf(start + MemoryRepository.RECALL_PAGE_SIZE, rows.size))
            }
        }
        val repository = MemoryRepository(dao)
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

        System.gc()
        val beforeRecall = runtime.totalMemory() - runtime.freeMemory()
        val repoSamples = ArrayList<Double>(queries.size * 3)
        var considered = 0
        repeat(3) {
            for (query in queries) {
                val start = System.nanoTime()
                considered = repository.searchRecallWithDiagnostics("scale-bench", query, limit = 5).considered
                repoSamples += (System.nanoTime() - start) / 1_000_000.0
            }
        }
        repoSamples.sort()
        System.gc()
        val afterRecall = runtime.totalMemory() - runtime.freeMemory()

        return SizeResult(
            size = size,
            considered = considered,
            engineLatencyP50Ms = percentile(engineSamples, 0.50),
            engineLatencyP95Ms = percentile(engineSamples, 0.95),
            repositoryLatencyP50Ms = percentile(repoSamples, 0.50),
            repositoryLatencyP95Ms = percentile(repoSamples, 0.95),
            corpusHeapMb = (heapAfter - heapBefore) / 1_048_576.0,
            retainedRecallHeapMb = (afterRecall - beforeRecall) / 1_048_576.0,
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
            appendLine("  \"note\": \"纯 JVM；引擎和仓库均用三个查询各采样三次。堆差值为 JVM 观测量，包含缓存和运行时波动\",")
            appendLine("  \"sizes\": [")
            append(results.joinToString(",\n") { result ->
                """    {
      "size": ${result.size},
      "considered": ${result.considered},
      "engineLatencyP50Ms": ${num(result.engineLatencyP50Ms)},
      "engineLatencyP95Ms": ${num(result.engineLatencyP95Ms)},
      "repositoryLatencyP50Ms": ${num(result.repositoryLatencyP50Ms)},
      "repositoryLatencyP95Ms": ${num(result.repositoryLatencyP95Ms)},
      "corpusHeapMb": ${num(result.corpusHeapMb)},
      "retainedRecallHeapMb": ${num(result.retainedRecallHeapMb)}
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
