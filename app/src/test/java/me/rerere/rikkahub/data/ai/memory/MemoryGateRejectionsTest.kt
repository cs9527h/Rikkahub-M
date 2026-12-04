package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tools.MemoryToolNames
import me.rerere.rikkahub.data.ai.tools.buildMemoryTools
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * RM-032：丢弃原因统计必须挂在两个生产入口上，而不是只活在 ValueGate 的单测里。
 *
 * 生产入口：
 * 1. 后台整理：`MemoryConsolidator` → `buildMemoryTools(..., valueGate = MemoryValueGate)`，
 *    WRITE / APPEND 被拒时记入 [MemoryGateRejections]；
 * 2. 历史提取：`HistoryMemoryManager.run` → `parseHistoryCandidates`，被拦候选的原因码由
 *    manager 汇总进同一个计数。
 */
class MemoryGateRejectionsTest {

    @Before
    fun resetTally() {
        MemoryGateRejections.reset()
    }

    @Test
    fun `tally mirrors gate dropped reasons`() {
        val inputs = listOf(
            MemoryFactInput(fact = "我每周三晚上去上陶艺课", evidence = "周三陶艺课"),
            MemoryFactInput(fact = "谢谢"),
            MemoryFactInput(fact = "明天的天气怎么样？"),
            MemoryFactInput(fact = "帮我查一下附近的素食店"),
        )
        val result = MemoryValueGate.judgeAll(inputs)
        MemoryGateRejections.recordAll(result.dropped)

        assertEquals(result.droppedByReason, MemoryGateRejections.snapshot())
        assertEquals(result.dropped.size, MemoryGateRejections.total)
        assertTrue(MemoryGateRejections.countOf(MemoryDropReason.FILLER_ONLY) >= 1)
        assertTrue(MemoryGateRejections.countOf(MemoryDropReason.QUESTION_ONLY) >= 1)
        assertTrue(MemoryGateRejections.countOf(MemoryDropReason.TRANSIENT_TASK) >= 1)
    }

    @Test
    fun `history extraction exposes dropped reasons for the manager tally`() {
        val excerpts = listOf(
            HistoryExcerpt("m1", "2020-01-01T00:00", "我住在杭州西湖区文一西路。帮我查一下明天的天气。谢谢。"),
        )
        val payload = """
            [
              {"segment":0,"category":"profile","subject":"居住地","fact":"我住在杭州西湖区文一西路。","evidence":"我住在杭州西湖区文一西路"},
              {"segment":0,"category":"ongoing","subject":"任务","fact":"帮我查一下明天的天气。","evidence":"帮我查一下明天的天气"}
            ]
        """.trimIndent()
        val parsed = parseHistoryCandidates(payload, excerpts, "job", "conversation")

        // 结构前置校验（证据长度/事实长度等）不过的候选不进入 ValueGate，也不计入 dropped；
        // 寒暄/问句类短文本在前置阶段就被挡下，FILLER_ONLY / QUESTION_ONLY 的判定覆盖见上面
        // 直接走 MemoryValueGate.judgeAll 的用例。
        assertEquals(1, parsed.candidates.size)
        assertEquals(1, parsed.dropped.size)
        assertEquals(MemoryDropReason.TRANSIENT_TASK, parsed.dropped.first().reason)

        // manager 生产路径就是把 parsed.dropped 汇总进计数。
        MemoryGateRejections.recordAll(parsed.dropped)
        assertEquals(1, MemoryGateRejections.total)
    }

    @Test
    fun `gated memory tools record rejections while chat path does not gate`() = runBlocking {
        val repository = MemoryRepository(FakeMemoryDAO())
        val gated = buildMemoryTools(repository, "auto", valueGate = MemoryValueGate).associateBy { it.name }

        call(gated, MemoryToolNames.APPEND) {
            put("path", "/topics/chat.md")
            put("content", "- [stated] 谢谢，辛苦你了")
            put("if_version", "new")
        }
        call(gated, MemoryToolNames.WRITE) {
            put("path", "/topics/noise.md")
            put("content", "- [stated] 帮我查一下明天的天气怎么样\n- [stated] 谢谢，辛苦你了\n")
            put("if_version", "new")
        }

        assertTrue("被工具层拦下的写入必须计入丢弃统计", MemoryGateRejections.total >= 2)
        assertTrue(MemoryGateRejections.snapshot().isNotEmpty())
    }

    private suspend fun call(
        tools: Map<String, me.rerere.ai.core.Tool>,
        name: String,
        args: JsonObjectBuilder.() -> Unit,
    ): JsonObject {
        val output = tools.getValue(name).execute(buildJsonObject(args))
        return Json.parseToJsonElement((output.single() as UIMessagePart.Text).text).jsonObject
    }
}
