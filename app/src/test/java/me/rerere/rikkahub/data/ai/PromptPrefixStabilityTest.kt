package me.rerere.rikkahub.data.ai

import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.ai.diagnostics.PromptPrefixAudit
import me.rerere.rikkahub.data.ai.memory.RecallInjection
import me.rerere.rikkahub.data.ai.memory.isRecallUser
import me.rerere.rikkahub.data.ai.memory.withRecallInjection
import me.rerere.rikkahub.data.model.Assistant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 上报的三个入口——离开数分钟再返回、从某条消息分支、继续生成——最终走的是同一条
 * `ChatRequestFactory.buildStep` 装配路径（系统提示词 → 基础消息 → 召回注入）。
 * 这里在真实装配函数上固定前缀稳定性：两次请求的系统提示词与共享历史必须逐字节一致，
 * 差异只能落在本轮问题之后的召回尾巴上，不能打断可缓存前缀。
 *
 * 三个入口共用同一路径的说明：
 * - 离开数分钟再返回：同一历史追加一条新问题后再次 `runTurn`；
 * - 分支：以同一段历史为基础重新生成助手候选；
 * - 继续生成：历史末尾是一条被打断的助手回复，从它上面继续请求。
 * 用例覆盖了前两种不同的消息入口形状，第三种以「末尾为助手消息」的历史形状单独断言。
 */
class PromptPrefixStabilityTest {

    private val assistant = Assistant(name = "A", enableMemory = true, systemPrompt = "稳定人设")
    private val model = Model(modelId = "m1", displayName = "M1")
    private val tools: List<Tool> = emptyList()

    private fun u1() = UIMessage.user("第一个问题：花生过敏能吃什么")
    private fun a1() = UIMessage.assistant("第一轮回答")
    private fun u2() = UIMessage.user("接着问：上周读的书呢")
    private fun a2() = UIMessage.assistant("第二轮回答")
    private fun u3() = UIMessage.user("回来再问：今天有什么安排")
    private fun partialA() = UIMessage.assistant("被打断到一半的回复")

    /**
     * 与 `buildStep` 相同的装配顺序：系统提示词 → 基础消息 → 召回注入。
     *
     * [recallText] 为 null 表示这一轮没有召回（关掉记忆、或记忆库空、或预算用尽），
     * 此时请求里不该多出任何合成消息。给了文本就按生产路径插在本轮问题之后。
     */
    private fun assemble(messages: List<UIMessage>, recallText: String? = ""): List<UIMessage> {
        val system = buildSystemPrompt(assistant, null, tools, model, messages)
        val base = buildBaseMessages(system, messages, assistant.contextMessageLimit)
        if (recallText == null) return base
        val latest = messages.lastOrNull { it.isRecallUser }
        val text = recallText.ifEmpty { "recall:${latest?.toText().orEmpty()}" }
        val injection = RecallInjection(
            scope = "assistant",
            prompt = text,
            matches = emptyList(),
            excerpts = emptyList(),
            elapsedMillis = 0,
            query = latest?.toText().orEmpty(),
            considered = 0,
            filtered = 0,
            broad = false,
            filterReasons = emptyMap(),
        )
        return base.withRecallInjection(injection, latest?.id)
    }

    @Test
    fun `idle return keeps system prompt and shared history byte-identical`() {
        // 第一轮：历史 [u1, a1]，本轮问题 u2。
        val roundA = assemble(listOf(u1(), a1(), u2()))
        // 离开数分钟后返回：历史 [u1, a1, u2, a2]，本轮问题 u3。
        val roundB = assemble(listOf(u1(), a1(), u2(), a2(), u3()))

        val report = PromptPrefixAudit.compare(
            PromptPrefixAudit.fingerprint(roundA),
            PromptPrefixAudit.fingerprint(roundB),
        )

        // 共享前缀 = 系统 + u1 + a1 + u2；分叉只发生在新增历史 u3 及其召回尾巴之后。
        assertEquals(4, report.commonPrefix)
        assertEquals(4, report.firstDivergence)
        assertEquals(roundA[0].toText(), roundB[0].toText())
        assertEquals(roundA[1].toText(), roundB[1].toText())
        assertEquals(roundA[2].toText(), roundB[2].toText())
        assertEquals(roundA[3].toText(), roundB[3].toText())
    }

    @Test
    fun `two branches off the same history share the full prefix`() {
        val history = listOf(u1(), a1(), u2())
        val branchA = assemble(history)
        val branchB = assemble(history)

        val report = PromptPrefixAudit.compare(
            PromptPrefixAudit.fingerprint(branchA),
            PromptPrefixAudit.fingerprint(branchB),
        )

        // 同一段历史派生的两个分支：系统、整段历史以及同问题派生的召回尾巴都逐字一致，
        // 不存在前缀分叉（分叉只能来自之后追加的候选回复）。
        assertEquals(history.size + 2, report.commonPrefix)
        assertEquals(null, report.firstDivergence)
    }

    @Test
    fun `continuation keeps the prefix before the interrupted reply stable`() {
        // 原始首轮：历史里只有 u1。
        val first = assemble(listOf(u1()))
        // 继续生成：历史末尾是一条被打断的助手回复。
        val continued = assemble(listOf(u1(), partialA()))

        val report = PromptPrefixAudit.compare(
            PromptPrefixAudit.fingerprint(first),
            PromptPrefixAudit.fingerprint(continued),
        )

        // 系统 + u1 + 同问题召回尾巴逐字一致；被打断的部分回复排在召回之后，继续请求才多出这一段。
        assertEquals(3, report.commonPrefix)
        assertEquals(3, report.firstDivergence)
        assertEquals(first[0].toText(), continued[0].toText())
        assertEquals(first[1].toText(), continued[1].toText())
        assertTrue(continued[2].isSynthetic)
        assertEquals(me.rerere.ai.core.MessageRole.ASSISTANT, continued[3].role)
    }

    /**
     * 记忆在后台被整理/更新后，下一轮只允许尾部那条合成消息变化。
     * 这是「开启记忆后命中率下降」最需要排除的一条：整理改了记忆库，但历史前缀不能跟着改。
     */
    @Test
    fun `memory updated between turns only changes the injected tail`() {
        val history = listOf(u1(), a1(), u2())
        val before = assemble(history, "recall-before-consolidation: 旧内容")
        val after = assemble(history, "recall-after-consolidation: 整理后的内容")

        val report = PromptPrefixAudit.compare(
            PromptPrefixAudit.fingerprint(before),
            PromptPrefixAudit.fingerprint(after),
        )

        // 系统 + u1 + a1 + u2 = 4 条不动，分叉只能发生在紧随本轮问题的合成消息上。
        assertEquals(4, report.commonPrefix)
        assertEquals(4, report.firstDivergence)
        assertEquals(before[1].toText(), after[1].toText())
        assertEquals(before[3].toText(), after[3].toText())
    }

    /** 删除记忆（或关掉记忆）后请求里不再有合成消息：前缀仍应完整保留到最后一条真实用户消息。 */
    @Test
    fun `deleting memory only shortens the tail`() {
        val history = listOf(u1(), a1(), u2())
        val withMemory = assemble(history, "recall: 待删除的记忆")
        val withoutMemory = assemble(history, recallText = null)

        val report = PromptPrefixAudit.compare(
            PromptPrefixAudit.fingerprint(withMemory),
            PromptPrefixAudit.fingerprint(withoutMemory),
        )

        assertEquals(4, report.commonPrefix)
        assertEquals(4, report.firstDivergence)
        assertEquals(4, withoutMemory.size)
    }

    /** 第一次打开记忆：只多出尾部一条，历史一条都不能动。 */
    @Test
    fun `turning memory on for the first time keeps the history prefix`() {
        val history = listOf(u1(), a1(), u2())
        val off = assemble(history, recallText = null)
        val on = assemble(history, "recall: 第一次召回")

        val report = PromptPrefixAudit.compare(
            PromptPrefixAudit.fingerprint(off),
            PromptPrefixAudit.fingerprint(on),
        )

        assertEquals(4, report.commonPrefix)
        assertEquals(4, report.firstDivergence)
        assertEquals(5, on.size)
    }

    /**
     * 进程重启后重建请求：合成消息从不写回会话历史，所以重启前后发出的请求必须逐条相同。
     * 这一条挡住「重启后前缀莫名多出一条旧召回」这类回归。
     */
    @Test
    fun `process restart rebuilds a byte-identical request`() {
        val history = listOf(u1(), a1(), u2(), a2(), u3())
        val first = assemble(history)
        // 重启 = 用同一段持久化历史重新装配；没有任何内存态参与。
        val afterRestart = assemble(listOf(u1(), a1(), u2(), a2(), u3()))

        val report = PromptPrefixAudit.compare(
            PromptPrefixAudit.fingerprint(first),
            PromptPrefixAudit.fingerprint(afterRestart),
        )

        assertEquals(first.size, report.commonPrefix)
        assertEquals(null, report.firstDivergence)
    }
}
