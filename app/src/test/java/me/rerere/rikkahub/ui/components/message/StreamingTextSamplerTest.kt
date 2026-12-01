package me.rerere.rikkahub.ui.components.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
