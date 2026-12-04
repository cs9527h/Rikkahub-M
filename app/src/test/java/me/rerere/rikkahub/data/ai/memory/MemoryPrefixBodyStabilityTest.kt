package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.test.runTest
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.ai.diagnostics.CanonicalRequestBody
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.MemoryFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 前缀缓存稳定性：在 20K / 40K / 50K 字符上下文下，同一会话多轮请求的
 * **最终请求体**（序列化后的 messages JSON 字节）里，system 与历史前缀必须字节级一致；
 * 新一轮召回只追加到最新一条用户消息，不改写前面的任何内容。
 *
 * 这里比对的是 [CanonicalRequestBody] 序列化后的请求体字节，不是中间消息 DTO。
 * 供应商侧真实前缀缓存命中（读缓存 token 半价等）需要真实 API Key，属于外部阻塞项，
 * 本用例只锁定「发出去之前前缀不变」这一可在本地验证的契约。
 */
class MemoryPrefixBodyStabilityTest {

    private companion object {
        const val REPORT_DIR = "build/reports/memory-recall"
        val CONTEXT_SIZES = listOf(20_000, 40_000, 50_000)
    }

    private val assistant = Assistant(name = "P", enableMemory = true)

    private class FixedStore : MemoryRecallStore {
        private val memory = MemoryFile(
            "/topics/note.md",
            "---\ntitle: 记录\n---\n\n- [stated] 固定注入的记忆内容，两轮都相同",
            1,
        )

        override suspend fun search(scope: String, query: String) =
            RecallResult(listOf(memory), 1, 0, query, broad = false, filterReasons = emptyMap())

        override suspend fun file(scope: String, path: String): MemoryFile? = null
    }

    @Test
    fun `stable prefix bytes are identical across turns at 20K 40K 50K`() = runTest {
        val store = FixedStore()
        val report = mutableListOf<String>()

        for (target in CONTEXT_SIZES) {
            val history = history(target)
            val turn1 = history + UIMessage.user("第一轮问题：花生过敏能吃什么")
            val turn2 = history + UIMessage.user("第二轮问题：蜘蛛害怕怎么办")

            val injection1 = buildRecallInjection(assistant, "第一轮问题：花生过敏能吃什么", false, store)
            val injection2 = buildRecallInjection(assistant, "第二轮问题：蜘蛛害怕怎么办", false, store)
            val body1 = turn1.withRecallInjection(injection1)
            val body2 = turn2.withRecallInjection(injection2)

            // 每条请求都以「用户消息 + 召回合成的尾巴」结束；两轮之间可复用的前缀是除这两条之外的
            // 全部消息，必须字节级一致。
            assertEquals(target.toString(), 2, body1.size - history.size)
            val prefix1 = CanonicalRequestBody.bodyBytes(body1.dropLast(2))
            val prefix2 = CanonicalRequestBody.bodyBytes(body2.dropLast(2))
            assertArrayEquals("${target} 字符上下文：system/历史前缀必须字节级一致", prefix1, prefix2)

            // 用户消息本身两轮不同（问题不同），但它必须与原始问题逐字一致 ——
            // 召回文本一旦并进这条消息，下一轮就会从这条开始重算前缀。
            assertArrayEquals(
                "用户消息必须保持原样，不被召回改写",
                CanonicalRequestBody.bodyBytes(listOf(turn1.last())),
                CanonicalRequestBody.bodyBytes(listOf(body1[body1.lastIndex - 1])),
            )
            assertFalse(body1[body1.lastIndex - 1].toText().contains("固定注入的记忆内容"))

            // 随问题变化的召回只出现在最后那条合成消息里（本轮新增内容落在尾巴上）。
            assertTrue(body1.last().isSynthetic)
            assertTrue(body1.last().toText().contains("固定注入的记忆内容"))
            assertEquals(injection1?.prompt, body1.last().toText())
            assertEquals(injection2?.prompt, body2.last().toText())

            val actualChars = history.sumOf { it.toText().length }
            report.add("    {\"targetChars\": $target, \"actualHistoryChars\": $actualChars, " +
                "\"prefixBytes\": ${prefix1.size}, \"stable\": true}")
            println("RM-PREFIX target=$target actualHistoryChars=$actualChars prefixBytes=${prefix1.size} stable=true")
            assertTrue("历史长度应达到目标规模", actualChars >= target)
        }

        writeReport(report)
    }

    private fun history(targetChars: Int): List<UIMessage> {
        val msgs = mutableListOf(UIMessage.system("稳定的系统人设与记忆工具规则，逐字不变。"))
        var i = 0
        while (msgs.sumOf { it.toText().length } < targetChars) {
            msgs += UIMessage.user("历史消息 $i：这段历史在多轮之间必须保持逐字不变，不被新一轮召回改写。")
            msgs += UIMessage.assistant("历史回复 $i：同样保持不变，保留原始上下文与顺序。")
            i++
        }
        return msgs
    }

    private fun writeReport(entries: List<String>) {
        val dir = File(REPORT_DIR).apply { mkdirs() }
        val json = buildString {
            appendLine("{")
            appendLine("  \"kind\": \"prefix-body-stability\",")
            appendLine("  \"note\": \"比对序列化后的请求体字节；供应商侧真实缓存命中需真实 API Key（外部阻塞）\",")
            appendLine("  \"checks\": [")
            append(entries.joinToString(",\n"))
            appendLine()
            appendLine("  ]")
            appendLine("}")
        }
        File(dir, "prefix-stability.json").writeText(json)
    }
}
