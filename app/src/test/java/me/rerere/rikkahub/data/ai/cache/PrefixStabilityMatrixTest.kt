package me.rerere.rikkahub.data.ai.cache

import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.estimateTokenCount
import me.rerere.rikkahub.data.ai.diagnostics.CanonicalRequestBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

/**
 * 2.4.0「Prompt Cache 命中率」P0 离线矩阵：在真实装配纯函数 + 真实 Provider 序列化路径上，
 * 逐场景比对相邻请求的最终请求体，锁定「除允许变化的尾巴（本轮问题 / 召回合成消息）外，
 * 前缀字节级稳定」。
 *
 * 覆盖：长会话连续发送；切后台 5/10/15/30 分钟；记忆整理前后；分支；编辑/重新生成；
 * 记忆更新与删除；工具调用往返；上下文压缩；20K/40K/50K/100K Token 长上下文。
 *
 * 注意：本用例只验证「发出去之前前缀不变」。供应商侧真实前缀缓存命中（读缓存半价等）
 * 需要真实 API Key 与网络，属外部阻塞项，不在此宣称命中率已恢复。
 */
class PrefixStabilityMatrixTest {

    private val baseTime = LocalDateTime(2026, 11, 20, 9, 0)

    private fun LocalDateTime.addMinutes(minutes: Long): LocalDateTime =
        toInstant(TimeZone.UTC).plus(minutes.minutes).toLocalDateTime(TimeZone.UTC)

    private fun history(rounds: Int, start: LocalDateTime = baseTime): List<UIMessage> = buildList {
        repeat(rounds) { index ->
            add(PrefixStabilityHarness.user("历史第 $index 轮用户问题：保持逐字不变的上下文。", start.addMinutes((index * 2).toLong())))
            add(PrefixStabilityHarness.assistant("历史第 $index 轮助手回复：同样保持顺序与原文。", start.addMinutes((index * 2 + 1).toLong())))
        }
    }

    @Test
    fun `S1 steady multi-turn conversation reuses the history prefix on every protocol`() = runBlocking {
        val harness = PrefixStabilityHarness()
        val h = history(3)
        val q1 = PrefixStabilityHarness.user("第一轮问题：接着上面的上下文继续。", baseTime.addMinutes(7))
        val a1 = PrefixStabilityHarness.assistant("第一轮回复：给结论。", baseTime.addMinutes(8))
        val q2 = PrefixStabilityHarness.user("第二轮问题：换一个相关问题。", baseTime.addMinutes(9))

        PrefixStabilityHarness.Protocol.values().forEach { protocol ->
            val msg1 = harness.assemble(protocol, h, q1, harness.recallFor(q1.toText()))
            val msg2 = harness.assemble(protocol, h + q1 + a1, q2, harness.recallFor(q2.toText()))
            val body1 = harness.capture(protocol, msg1)
            val body2 = harness.capture(protocol, msg2)
            val report = harness.compare("S1-steady", protocol, body1, body2)

            // 公共前缀：system + 历史 + 上一轮问题。首处分歧的绝对下标随协议（system 是否单列）
            // 与工具消息拆分而变，这里只锁定「分歧不腐蚀公共前缀」+ 公共切片字节级一致。
            assertTrue("$protocol 分歧点落进了稳定前缀：${report.describe()}", report.divergenceInsidePrefix)
            assertTrue("$protocol 历史复用比例过低：${report.reusedMessageRatio}", report.reusedMessageRatio > 0.7)
            val shared = 1 + h.size + 1
            assertArrayEquals(
                "$protocol 公共前缀切片字节不一致",
                CanonicalRequestBody.bodyBytes(msg1.take(shared)),
                CanonicalRequestBody.bodyBytes(msg2.take(shared)),
            )
        }
        harness.writeReport()
    }

    @Test
    fun `S2 idle gaps 5 10 15 30 minutes do not move the serialized prefix`() = runBlocking {
        val harness = PrefixStabilityHarness()
        val h = history(2)
        PrefixStabilityHarness.Protocol.values().forEach { protocol ->
            listOf(5, 10, 15, 30).forEach { gap ->
                // 历史消息时间戳整体前移 gap 分钟；createdAt 不进请求体，序列化前缀必须不变。
                val shifted = h.map { msg -> msg.copy(createdAt = msg.createdAt.addMinutes(-gap.toLong())) }
                val q = PrefixStabilityHarness.user("间隔 ${gap} 分钟后的问题。", baseTime.addMinutes(gap.toLong()))
                val bodyA = harness.capture(protocol, harness.assemble(protocol, h, q, harness.recallFor(q.toText())))
                val bodyB = harness.capture(protocol, harness.assemble(protocol, shifted, q, harness.recallFor(q.toText())))
                val report = harness.compare("S2-idle-$gap", protocol, bodyA, bodyB)

                assertEquals("$protocol gap=$gap 前缀被历史时间戳改动", null, report.firstDivergentElement)
                assertEquals("$protocol gap=$gap 复用比例不是 100%", 1.0, report.reusedMessageRatio, 1e-9)
            }
        }
        harness.writeReport()
    }

    @Test
    fun `S3 consolidation before and after leaves system prompt and history bytes stable`() = runBlocking {
        val harness = PrefixStabilityHarness()
        harness.seedMemory("/preferences.md", """
            ---
            name: preferences
            ---

            - [stated] 回答尽量短，先给结论
        """.trimIndent())

        val h = history(2)
        val q1 = PrefixStabilityHarness.user("整理前的问题：记一下我的偏好。", baseTime.addMinutes(5))
        val q2 = PrefixStabilityHarness.user("整理后的问题：继续。", baseTime.addMinutes(6))

        val protocol = PrefixStabilityHarness.Protocol.CLAUDE
        val system1 = me.rerere.rikkahub.data.ai.buildSystemPrompt(
            assistant = harness.assistantForTest(),
            conversationSystemPrompt = null,
            tools = harness.tools,
            model = harness.model(protocol),
            messages = h + q1,
        )

        // 后台整理往偏好里补了一条稳定偏好；核心关系层随之更新。
        harness.appendMemory("/preferences.md", "- [stated] 代码注释用中文")

        val system2 = me.rerere.rikkahub.data.ai.buildSystemPrompt(
            assistant = harness.assistantForTest(),
            conversationSystemPrompt = null,
            tools = harness.tools,
            model = harness.model(protocol),
            messages = h + q2,
        )

        val body1 = harness.capture(protocol, harness.assemble(protocol, h, q1, harness.recallFor(q1.toText())))
        val body2 = harness.capture(protocol, harness.assemble(protocol, h, q2, harness.recallFor(q2.toText())))
        val report = harness.compare("S3-consolidation", protocol, body1, body2)

        // 系统提示词是静态规则，整理记忆不允许改写 system 文本。
        assertEquals("整理前后系统提示词被改动", system1, system2)
        assertTrue("分歧点落进稳定前缀：${report.describe()}", report.divergenceInsidePrefix)
        harness.writeReport()
    }

    @Test
    fun `S4 two branch replies share the history prefix`() = runBlocking {
        val harness = PrefixStabilityHarness()
        val h = history(2)
        val branchA = PrefixStabilityHarness.assistant("分支 A 回复。", baseTime.addMinutes(5))
        val branchB = PrefixStabilityHarness.assistant("分支 B 回复。", baseTime.addMinutes(5))
        val q = PrefixStabilityHarness.user("分支后继续提问。", baseTime.addMinutes(6))

        val protocol = PrefixStabilityHarness.Protocol.OPENAI_CHAT
        val msgA = harness.assemble(protocol, h + branchA, q, harness.recallFor(q.toText()))
        val msgB = harness.assemble(protocol, h + branchB, q, harness.recallFor(q.toText()))
        val bodyA = harness.capture(protocol, msgA)
        val bodyB = harness.capture(protocol, msgB)
        val report = harness.compare("S4-branch", protocol, bodyA, bodyB)

        assertTrue("分支分歧点落进稳定前缀：${report.describe()}", report.divergenceInsidePrefix)
        assertArrayEquals(
            "分支公共历史前缀字节不一致",
            CanonicalRequestBody.bodyBytes(msgA.take(1 + h.size)),
            CanonicalRequestBody.bodyBytes(msgB.take(1 + h.size)),
        )
        harness.writeReport()
    }

    @Test
    fun `S5 regenerated assistant reply keeps the earlier user prefix`() = runBlocking {
        val harness = PrefixStabilityHarness()
        val u1 = PrefixStabilityHarness.user("原始用户问题。", baseTime)
        val original = PrefixStabilityHarness.assistant("第一次生成的回复。", baseTime.addMinutes(1))
        val regenerated = PrefixStabilityHarness.assistant("重新生成的回复。", baseTime.addMinutes(2))
        val q = PrefixStabilityHarness.user("接着重新生成的版本继续。", baseTime.addMinutes(3))

        val protocol = PrefixStabilityHarness.Protocol.GEMINI
        val msgOriginal = harness.assemble(protocol, listOf(u1, original), q, harness.recallFor(q.toText()))
        val msgRegen = harness.assemble(protocol, listOf(u1, regenerated), q, harness.recallFor(q.toText()))
        val bodyOriginal = harness.capture(protocol, msgOriginal)
        val bodyRegen = harness.capture(protocol, msgRegen)
        val report = harness.compare("S5-regenerate", protocol, bodyOriginal, bodyRegen)

        // 公共前缀：system + 原始用户问题；分歧发生在助手回复槽位（允许的历史分支变化）。
        assertTrue("重新生成的分歧点落进稳定前缀：${report.describe()}", report.divergenceInsidePrefix)
        assertArrayEquals(
            "重新生成后原始用户问题前缀被改写",
            CanonicalRequestBody.bodyBytes(msgOriginal.take(2)),
            CanonicalRequestBody.bodyBytes(msgRegen.take(2)),
        )
        harness.writeReport()
    }

    @Test
    fun `S6 memory update keeps earlier facts and reflects the new fact in the recall tail`() = runBlocking {
        val harness = PrefixStabilityHarness()
        harness.seedMemory("/profile.md", """
            ---
            name: profile
            ---

            - [stated] 我在杭州做 Android 开发
        """.trimIndent())

        val h = history(1)
        // 同一问题前后各发一轮：召回命中同一份档案，便于核对「旧事实保留 + 新事实进入尾巴」。
        val question = "说说我的背景和技术栈"
        val q1 = PrefixStabilityHarness.user(question, baseTime)
        val bodyBefore = harness.capture(
            PrefixStabilityHarness.Protocol.OPENAI_CHAT,
            harness.assemble(PrefixStabilityHarness.Protocol.OPENAI_CHAT, h, q1, harness.recallFor(question)),
        )
        assertTrue("整理前应带旧事实", bodyBefore.contains("杭州做 Android"))

        harness.appendMemory("/profile.md", "- [stated] 常用 Kotlin 与 Compose")
        // 仓库层：旧事实不得被覆盖，新事实落盘。
        val stored = harness.memoryContent("/profile.md").orEmpty()
        assertTrue("更新后旧事实在仓库里被覆盖", stored.contains("杭州做 Android"))
        assertTrue("更新后新事实未落盘", stored.contains("Kotlin 与 Compose"))

        val q2 = PrefixStabilityHarness.user(question, baseTime.addMinutes(1))
        val bodyAfter = harness.capture(
            PrefixStabilityHarness.Protocol.OPENAI_CHAT,
            harness.assemble(PrefixStabilityHarness.Protocol.OPENAI_CHAT, h, q2, harness.recallFor(question)),
        )
        assertTrue("更新后新事实被注入", bodyAfter.contains("Kotlin 与 Compose"))
        harness.writeReport()
    }

    @Test
    fun `S7 deleted memory disappears from the next request while other facts remain`() = runBlocking {
        val harness = PrefixStabilityHarness()
        harness.seedMemory("/topics/food.md", """
            ---
            name: food
            ---

            - [stated] 对花生严重过敏
        """.trimIndent())
        harness.seedMemory("/preferences.md", """
            ---
            name: preferences
            ---

            - [stated] 回答尽量短
        """.trimIndent())

        val h = history(1)
        val q = PrefixStabilityHarness.user("查一下饮食禁忌和回答偏好。", baseTime)
        val bodyBefore = harness.capture(
            PrefixStabilityHarness.Protocol.CLAUDE,
            harness.assemble(PrefixStabilityHarness.Protocol.CLAUDE, h, q, harness.recallFor("花生过敏 回答偏好")),
        )
        assertTrue("删除前应含被删事实", bodyBefore.contains("花生严重过敏"))

        harness.deleteMemory("/topics/food.md")

        val bodyAfter = harness.capture(
            PrefixStabilityHarness.Protocol.CLAUDE,
            harness.assemble(PrefixStabilityHarness.Protocol.CLAUDE, h, q, harness.recallFor("花生过敏 回答偏好")),
        )
        assertFalse("删除的记忆不得继续注入：${bodyAfter.take(500)}", bodyAfter.contains("花生严重过敏"))
        assertTrue("未删除的偏好仍在", bodyAfter.contains("回答尽量短"))
        harness.writeReport()
    }

    @Test
    fun `S8 tool-call round trip keeps the tool history prefix stable`() = runBlocking {
        val harness = PrefixStabilityHarness()
        val u1 = PrefixStabilityHarness.user("读一下记忆文件。", baseTime)
        val toolCall = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                UIMessagePart.Tool(
                    toolCallId = "call_prefix_1",
                    toolName = "memory_read",
                    input = "{\"paths\":[\"/preferences.md\"]}",
                    output = listOf(UIMessagePart.Text("- [stated] 回答尽量短")),
                ),
            ),
            createdAt = baseTime.addMinutes(1),
        )
        val a1 = PrefixStabilityHarness.assistant("已读取偏好。", baseTime.addMinutes(2))
        val history = listOf(u1, toolCall, a1)

        val q1 = PrefixStabilityHarness.user("接着工具结果继续。", baseTime.addMinutes(3))
        val q2 = PrefixStabilityHarness.user("再问一个相关问题。", baseTime.addMinutes(4))

        val protocol = PrefixStabilityHarness.Protocol.OPENAI_CHAT
        val msg1 = harness.assemble(protocol, history, q1, harness.recallFor(q1.toText()))
        val msg2 = harness.assemble(protocol, history, q2, harness.recallFor(q2.toText()))
        val body1 = harness.capture(protocol, msg1)
        val body2 = harness.capture(protocol, msg2)
        val report = harness.compare("S8-tool-roundtrip", protocol, body1, body2)

        assertTrue("工具往返历史被改动：${report.describe()}", report.divergenceInsidePrefix)
        assertArrayEquals(
            "工具往返历史前缀字节不一致",
            CanonicalRequestBody.bodyBytes(msg1.take(1 + history.size)),
            CanonicalRequestBody.bodyBytes(msg2.take(1 + history.size)),
        )
        harness.writeReport()
    }

    @Test
    fun `S9 compression request shares the chat history prefix byte for byte`() {
        val harness = PrefixStabilityHarness()
        val h = history(3)
        val chatQuestion = PrefixStabilityHarness.user("普通对话问题。", baseTime.addMinutes(7))
        val compressQuestion = PrefixStabilityHarness.user("[Compression summary of earlier conversation]", baseTime.addMinutes(7))

        val chatMessages = harness.assemble(PrefixStabilityHarness.Protocol.OPENAI_CHAT, h, chatQuestion, null)
        val compressMessages = harness.assemble(PrefixStabilityHarness.Protocol.OPENAI_CHAT, h, compressQuestion, null)

        val sharedCount = h.size
        assertArrayEquals(
            "压缩请求与对话请求的历史前缀必须字节级一致",
            CanonicalRequestBody.bodyBytes(chatMessages.take(sharedCount + 1)),
            CanonicalRequestBody.bodyBytes(compressMessages.take(sharedCount + 1)),
        )
        harness.writeReport()
    }

    @Test
    fun `S10 long context 20K 40K 50K 100K keeps prefix stable`() = runBlocking {
        val harness = PrefixStabilityHarness()
        val targets = listOf(20_000, 40_000, 50_000)
        targets.forEach { target ->
            val h = longHistory(target)
            val q1 = PrefixStabilityHarness.user("长上下文第一轮问题。", baseTime.addMinutes(1))
            val a1 = PrefixStabilityHarness.assistant("长上下文第一轮回复。", baseTime.addMinutes(2))
            val q2 = PrefixStabilityHarness.user("长上下文第二轮问题。", baseTime.addMinutes(3))
            PrefixStabilityHarness.Protocol.values().forEach { protocol ->
                val body1 = harness.capture(protocol, harness.assemble(protocol, h, q1, harness.recallFor(q1.toText())))
                val body2 = harness.capture(protocol, harness.assemble(protocol, h + a1, q2, harness.recallFor(q2.toText())))
                val report = harness.compare("S10-ctx-$target", protocol, body1, body2)
                assertTrue("${target}Token ${protocol.label} 前缀被改动：${report.describe()}", report.divergenceInsidePrefix)
            }
        }

        // 100K 只在 OpenAI 兼容通道跑一条，控制 JVM 单测内存与时长。
        val huge = longHistory(100_000)
        val q1 = PrefixStabilityHarness.user("百 K 上下文第一轮。", baseTime)
        val a1 = PrefixStabilityHarness.assistant("百 K 上下文回复。", baseTime.addMinutes(1))
        val q2 = PrefixStabilityHarness.user("百 K 上下文第二轮。", baseTime.addMinutes(2))
        val body1 = harness.capture(
            PrefixStabilityHarness.Protocol.OPENAI_CHAT,
            harness.assemble(PrefixStabilityHarness.Protocol.OPENAI_CHAT, huge, q1, harness.recallFor(q1.toText())),
        )
        val body2 = harness.capture(
            PrefixStabilityHarness.Protocol.OPENAI_CHAT,
            harness.assemble(PrefixStabilityHarness.Protocol.OPENAI_CHAT, huge + a1, q2, harness.recallFor(q2.toText())),
        )
        val report = harness.compare("S10-ctx-100000", PrefixStabilityHarness.Protocol.OPENAI_CHAT, body1, body2)
        assertTrue("100K 前缀被改动：${report.describe()}", report.divergenceInsidePrefix)
        harness.writeReport()
    }

    private fun longHistory(targetTokens: Int): List<UIMessage> {
        val messages = mutableListOf<UIMessage>()
        var tokens = 0
        var index = 0
        while (tokens < targetTokens) {
            val text = "长上下文历史条目 $index：这段文本用于把上下文推到目标 Token 量级，多轮之间保持逐字不变。"
            messages += PrefixStabilityHarness.user(text, baseTime.addMinutes(index * 2L))
            messages += PrefixStabilityHarness.assistant("回复 $index：保持不变。", baseTime.addMinutes(index * 2L + 1))
            tokens = estimateTokenCount(messages.joinToString("\n") { it.toText() })
            index++
        }
        return messages
    }
}
