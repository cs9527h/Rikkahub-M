package me.rerere.rikkahub.ui.pages.chat

import android.content.ComponentCallbacks2
import android.os.Debug
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertTrue

/**
 * RM-006 / RM-064 的逐轮内存证据。
 *
 * 之前只有「一段打印 + 一个 40MB 上限」：序列不落盘、不归档，红了也看不出是哪一轮涨的。
 * 这里把每次采样变成一条可归档的记录（PSS 三段 + Java 堆容量与存活量 + 逐轮增量），
 * 写进设备上 app 私有目录的 CSV，同时按 `RM006_PERF` 打 logcat；CI 里由
 * `scripts/ci/collect_perf_evidence.py` 从 AGP 归档的 logcat 还原成
 * `CI-chat-window-regression` 的 `perf/` CSV（connectedAndroidTest 跑完会卸包，事后 run-as 取不到）。
 *
 * 收敛判定沿用计划书的口径，不做放宽：
 * - 稳定态从第 3 轮（0 基下标 [WARM_ROUND_INDEX]）开始；
 * - 末 4 轮**每轮**总 PSS 增量必须 < [MAX_ROUND_DELTA_KB]（2MB）；
 * - 末轮相对第 3 轮必须 < [MAX_TOTAL_DELTA_KB]（20MB）。
 *
 * 为什么同时看 Java 存活堆：PSS 的 dalvik 段跟着 ART 的堆容量走，容量涨了不代表对象还在。
 * 只保留对象的那一面由 `javaLiveKb` 判定——真正泄漏时它是单调上涨，allocator 水位上涨时它是平的。
 */
internal data class HeapRound(
    val round: Int,
    val totalPssKb: Long,
    val dalvikPssKb: Long,
    val nativePssKb: Long,
    val javaCapacityKb: Long,
    val javaLiveKb: Long,
)

internal object PerfMemoryEvidence {
    private const val TAG = "RM006_PERF"

    /** 设备上 app 私有目录下的证据子目录，宿主侧按同名结构拉取。 */
    private const val DEVICE_DIR = "perf"

    /** 稳定态起点：第 3 轮（0 基下标 2），与 docs/perf 的历史口径一致。 */
    const val WARM_ROUND_INDEX = 2

    /** 末 4 轮每轮总 PSS 增量上限：2MB。真红就是真红，不放宽。 */
    const val MAX_ROUND_DELTA_KB = 2L * 1024

    /** 末轮相对第 3 轮的总增量上限：20MB。 */
    const val MAX_TOTAL_DELTA_KB = 20L * 1024

    /** Java 存活堆的总增量上限：8MB。对象真被留住时这里一定先红。 */
    const val MAX_JAVA_LIVE_DELTA_KB = 8L * 1024

    private fun read(round: Int): HeapRound {
        val runtime = Runtime.getRuntime()
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        val capacity = runtime.totalMemory()
        return HeapRound(
            round = round,
            totalPssKb = info.totalPss.toLong(),
            dalvikPssKb = info.dalvikPss.toLong(),
            nativePssKb = info.nativePss.toLong(),
            javaCapacityKb = capacity / 1024,
            javaLiveKb = (capacity - runtime.freeMemory()) / 1024,
        )
    }

    /**
     * 一轮一采样。
     *
     * 先 GC 三轮再读数：ART 不压缩，单次 GC 之后 allocator 的水位还在抖，
     * 拿一次读数当序列会把抖动写成趋势。三次读数里取 totalPss 居中的那一条（整条读数，
     * 不逐字段拼），避免波峰波谷。
     */
    fun sample(round: Int): HeapRound {
        val reads = ArrayList<HeapRound>(3)
        repeat(3) {
            System.gc()
            Thread.sleep(60)
            reads += read(round)
        }
        return reads.sortedBy { it.totalPssKb }[reads.size / 2]
    }

    /** 逐轮增量：`deltas[i]` 是第 i+2 轮相对第 i+1 轮的差。 */
    fun deltas(rounds: List<HeapRound>, metric: (HeapRound) -> Long): List<Long> =
        rounds.zipWithNext { previous, next -> metric(next) - metric(previous) }

    /**
     * 收敛判定（计划书口径）：末 4 轮每轮增量 < 2MB，且末轮 ≤ 第 3 轮 + 20MB。
     *
     * 失败信息里直接带整条序列与增量序列：CI 的 XML 只有断言消息，序列不在消息里就等于没证据。
     */
    fun assertConverges(label: String, rounds: List<HeapRound>) {
        require(rounds.size > WARM_ROUND_INDEX + 4) {
            "$label 至少需要 ${WARM_ROUND_INDEX + 5} 轮才能判定收敛，实际 ${rounds.size} 轮"
        }
        val totals = rounds.map { it.totalPssKb }
        val deltas = deltas(rounds) { it.totalPssKb }
        val warm = totals[WARM_ROUND_INDEX]
        val last = totals.last()
        val evidence = "totalPss(KB)=$totals 逐轮增量(KB)=$deltas " +
            "第3轮=${warm}KB 末轮=${last}KB 总增量=${last - warm}KB"

        val tail = deltas.takeLast(4)
        assertTrue(
            "$label 末 4 轮仍有单轮增量 ≥ ${MAX_ROUND_DELTA_KB}KB（$tail），PSS 未收敛；$evidence",
            tail.all { it < MAX_ROUND_DELTA_KB },
        )
        assertTrue(
            "$label 末轮相对第 3 轮涨了 ${last - warm}KB，超过 ${MAX_TOTAL_DELTA_KB}KB 上限；$evidence",
            last - warm < MAX_TOTAL_DELTA_KB,
        )
    }

    /**
     * 对象保留判定：Java 存活堆必须平台化。
     *
     * 这是「真泄漏」与「allocator/缓存水位」的分界——PSS 涨而这里平，说明涨的不是还活着的对象。
     */
    fun assertJavaHeapFlat(
        label: String,
        rounds: List<HeapRound>,
        maxTotalDeltaKb: Long = MAX_JAVA_LIVE_DELTA_KB,
    ) {
        require(rounds.size > WARM_ROUND_INDEX + 4) {
            "$label 至少需要 ${WARM_ROUND_INDEX + 5} 轮才能判定，实际 ${rounds.size} 轮"
        }
        val live = rounds.map { it.javaLiveKb }
        val capacity = rounds.map { it.javaCapacityKb }
        val deltas = deltas(rounds) { it.javaLiveKb }
        val growth = live.last() - live[WARM_ROUND_INDEX]
        val evidence = "javaLive(KB)=$live javaCapacity(KB)=$capacity " +
            "逐轮增量(KB)=$deltas 第3轮=${live[WARM_ROUND_INDEX]}KB 末轮=${live.last()}KB"

        assertTrue(
            "$label 末 4 轮仍有单轮存活堆增量 ≥ ${MAX_ROUND_DELTA_KB}KB（${deltas.takeLast(4)}）；$evidence",
            deltas.takeLast(4).all { it < MAX_ROUND_DELTA_KB },
        )
        assertTrue(
            "$label 存活堆相对第 3 轮涨了 ${growth}KB，超过 ${maxTotalDeltaKb}KB；$evidence",
            growth < maxTotalDeltaKb,
        )
    }

    /**
     * 把序列落成可复核的证据：一条 `RM006_PERF` logcat（CI 归档路径）+ 设备私有目录下的 CSV
     * （本机接设备调试用；CI 里以 logcat 还原的 CSV 为准）。
     *
     * 写文件失败不掩盖断言结果，只记一条警告：证据缺失时断言本身仍然有效。
     */
    fun publish(name: String, rounds: List<HeapRound>, notes: Map<String, String> = emptyMap()) {
        val csv = buildString {
            appendLine("round,total_pss_kb,dalvik_pss_kb,native_pss_kb,java_capacity_kb,java_live_kb,delta_kb")
            rounds.forEachIndexed { index, round ->
                val delta = if (index == 0) "" else (round.totalPssKb - rounds[index - 1].totalPssKb).toString()
                appendLine(
                    "${round.round},${round.totalPssKb},${round.dalvikPssKb},${round.nativePssKb}," +
                        "${round.javaCapacityKb},${round.javaLiveKb},$delta",
                )
            }
            notes.forEach { (key, value) -> appendLine("# $key=$value") }
        }
        Log.i(TAG, "series=$name\n$csv")
        runCatching {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val directory = File(context.filesDir, DEVICE_DIR).also { it.mkdirs() }
            File(directory, "$name.csv").writeText(csv)
        }.onFailure { Log.w(TAG, "无法写出 $name 的内存序列: $it") }
    }

    /**
     * 让进程像收到 `TRIM_MEMORY_COMPLETE` 一样丢掉可回收的应用缓存。
     *
     * 用来区分「缓存预热」与「对象泄漏」：trim 之后存活堆不升、PSS 也不再上涨，
     * 说明稳定态里没有还在被应用抓住的东西。
     */
    fun trimProcessCaches() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        runCatching {
            (context.applicationContext as? ComponentCallbacks2)
                ?.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
        }.onFailure { Log.w(TAG, "onTrimMemory 调用失败: $it") }
    }
}
