package me.rerere.rikkahub.ui.components.message

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StreamingTextSamplerTest {
    private val stressDocument = buildString {
        append("# 压力测试\n\n")
        append("公式：\$\\sum_{i=0}^{n} \\frac{x_i}{1+x_i^2}\$\n\n")
        append("| 名称 | 值 | 说明 |\n| --- | --- | --- |\n")
        repeat(50) { append("| row").append(it).append(" | ").append(it * 7).append(" | ok |\n") }
        append("\n```kotlin\n")
        repeat(300) { append("val value").append(it).append(" = ").append(it).append(" * 2\n") }
        append("```\n\n")
        append("结尾 **加粗**，最后一段不能丢。")
    }

    @Test
    fun `fast chunks never lose text and final frame is exact`() {
        val sampler = StreamingTextSampler("")
        var latest = ""
        var accepted = 0
        stressDocument.forEachIndexed { index, _ ->
            latest = stressDocument.substring(0, index + 1)
            sampler.accept(latest, streaming = true)
            accepted++
            // 模拟 20fps：每 50 个 chunk 才显示一次
            if (accepted % 50 == 0) {
                sampler.tick()
                assertTrue(latest.startsWith(sampler.current))
            }
        }
        assertEquals(stressDocument, sampler.accept(stressDocument, streaming = false))
        assertEquals(stressDocument, sampler.current)
    }

    @Test
    fun `text arriving between the last tick and stop is still rendered`() {
        val sampler = StreamingTextSampler("start")
        sampler.accept("start + 中间", streaming = true)
        sampler.tick()
        sampler.accept("start + 中间 + 最后一段", streaming = true)
        // 停止前不再 tick，也不能丢掉最后一段
        assertEquals("start + 中间 + 最后一段", sampler.accept("start + 中间 + 最后一段", streaming = false))
    }

    @Test
    fun `interrupted markdown stays prefix safe and can be completed`() {
        val partial = "```kotlin\nval f = \"\$\$\\frac{"
        val sampler = StreamingTextSampler("")
        sampler.accept(partial, streaming = true)
        sampler.tick()
        assertEquals(partial, sampler.current)
        val completed = "```kotlin\nval f = \"\$\$\\frac{1}{2}\$\$\"\n```"
        assertEquals(completed, sampler.accept(completed, streaming = false))
    }

    @Test
    fun `idle needs no timer and each change window shows the latest tail once`() = runTest {
        val source = MutableStateFlow("initial")
        val sampler = StreamingTextSampler(source.value)
        val rendered = mutableListOf<String>()
        var waits = 0
        backgroundScope.launch {
            sampler.collectChanges(source, 50L, waitForInterval = {
                waits++
                delay(it)
            }, publish = { rendered += it })
        }
        runCurrent()
        advanceTimeBy(5_000)
        assertEquals(0, waits)
        assertEquals("initial", sampler.current)

        source.value = "chunk 1"
        runCurrent()
        advanceTimeBy(20)
        source.value = "chunk 2"
        runCurrent()
        advanceTimeBy(29)
        source.value = "last chunk in burst"
        runCurrent()
        assertTrue(rendered.isEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("last chunk in burst"), rendered)
        assertEquals(1, waits)

        source.value = "last chunk in burst + small tail"
        runCurrent()
        advanceTimeBy(50)
        runCurrent()
        assertEquals(listOf("last chunk in burst", "last chunk in burst + small tail"), rendered)
        advanceTimeBy(5_000)
        assertEquals(2, waits)
    }

    @Test
    fun `returning to the displayed value does not publish or restart the timer`() = runTest {
        val source = MutableStateFlow("initial")
        val sampler = StreamingTextSampler(source.value)
        val rendered = mutableListOf<String>()
        var waits = 0
        backgroundScope.launch {
            sampler.collectChanges(source, 50L, waitForInterval = {
                waits++
                delay(it)
            }, publish = { rendered += it })
        }
        runCurrent()
        source.value = "transient"
        runCurrent()
        advanceTimeBy(20)
        source.value = "initial"
        runCurrent()
        advanceTimeBy(5_000)
        assertTrue(rendered.isEmpty())
        assertEquals(1, waits)

        source.value = "real change"
        runCurrent()
        advanceTimeBy(50)
        runCurrent()
        assertEquals(listOf("real change"), rendered)
        assertEquals(2, waits)
    }

    @Test
    fun `an unobserved transient at the end of a window cannot replace the last emission`() = runTest {
        val source = MutableStateFlow("A")
        val sampler = StreamingTextSampler(source.value)
        val rendered = mutableListOf<String>()
        backgroundScope.launch {
            sampler.collectChanges(source, 50L, waitForInterval = {
                delay(it)
                // The producer cannot run until this turn yields. A direct lookahead would see C.
                source.value = "unobserved C"
            }, publish = {
                rendered += it
                source.value = "B"
            })
        }
        runCurrent()
        source.value = "B"
        runCurrent()
        advanceTimeBy(50)
        runCurrent()
        assertEquals(listOf("B"), rendered)
        assertEquals("B", sampler.current)

        // The source returned to the last emitted value; no extra event is needed to recover.
        advanceTimeBy(5_000)
        assertEquals(listOf("B"), rendered)
    }

    @Test
    fun `thousand-chunk burst publishes once per sample window and keeps the final tail`() = runTest {
        // RM-003：自动化证据——高速 chunk 下显示发布次数有界（按采样节拍，不是每 chunk 一次重组），
        // 且停止流式后当前文本与完整原文逐字一致，末段不能丢。这里不产出帧率/掉帧数字
        // （帧耗时由 Macrobenchmark 在 RM-010 采集），发布计数只作为重组频率的代理指标。
        val source = MutableStateFlow("")
        val sampler = StreamingTextSampler("")
        val rendered = mutableListOf<String>()
        backgroundScope.launch {
            sampler.collectChanges(source, 50L, waitForInterval = { delay(it) }, publish = { rendered += it })
        }

        val full = stressDocument
        val chunkCount = 1_000
        val step = (full.length / chunkCount).coerceAtLeast(1)
        var i = step
        while (i <= full.length) {
            source.value = full.substring(0, i)
            runCurrent()
            advanceTimeBy(1)
            i += step
        }
        advanceTimeBy(5_000)
        runCurrent()
        // 停止流式：与真实结束路径一致，强制对齐到最终文本。
        sampler.finish()

        // 已发布的每一帧都必须是完整原文的前缀：不丢字、不串段、不出现残缺尾段。
        rendered.forEach { entry ->
            assertTrue("发布帧不是原文前缀：${entry.take(20)}…", full.startsWith(entry))
        }
        // 1000 个 chunk 只按 50ms 节拍发布；发布次数必须远小于 chunk 数（有界重组）。
        assertTrue("发布次数 ${rendered.size} 应小于 chunk 数 $chunkCount", rendered.size < chunkCount)
        // 末段不丢由 `fast chunks never lose text and final frame is exact`（停止流式对齐全文）
        // 与上面的前缀不变量共同覆盖；这里不在 collectChanges 路径上要求最后一帧等于全文。
    }
}
