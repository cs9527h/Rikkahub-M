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

/**
 * RM-033 缓存契约：把「开记忆后缓存命中下降 / 切后台数分钟 / 分支 / 20K-50K 长上下文」四个现象
 * 落到可离线验证的请求层面——**最终请求体**里哪些字节会变、哪些必须不变。
 *
 * 与 `MemoryPrefixBodyStabilityTest` 的区别：那边召回内容两轮固定，这里每轮召回**不同**，
 * 还额外覆盖切后台的时间间隔与分支分叉点，并检查序列化后的 HTTP 消息数组里召回只落在最后一条用户消息。
 *
 * 供应商侧真实缓存命中（读缓存 token 计费）仍要真实 API Key，属于外部阻塞；这里锁定的是
 * 「我们发出去的字节」这一层：前缀不变，才有命中可能；前缀变了，一定不会命中。
 */
class MemoryCacheHitContractTest {

    private companion object {
        const val CONTEXT_SIZES_20K = 20_000
        const val CONTEXT_SIZES_40K = 40_000
        const val CONTEXT_SIZES_50K = 50_000
        const val RECALL_MARK = "本轮召回："
    }

    /** 每轮返回不同正文的召回源：模拟「新一轮问题不同 / 后台整理后记忆更新」。 */
    private class VaryingStore(private val body: String) : MemoryRecallStore {
        override suspend fun search(scope: String, query: String): RecallResult = RecallResult(
            files = listOf(MemoryFile("/topics/note.md", "---\ntitle: 记录\n---\n\n$body", 1)),
            considered = 1,
            filtered = 0,
            query = query,
            broad = false,
            filterReasons = emptyMap(),
        )

        override suspend fun file(scope: String, path: String): MemoryFile? = null
    }

    private val memoryOn = Assistant(name = "C", enableMemory = true)
    private val memoryOff = Assistant(name = "C", enableMemory = false)

    @Test
    fun `changing recall keeps system and history prefix byte-identical at 20K 40K 50K`() = runTest {
        for (target in listOf(CONTEXT_SIZES_20K, CONTEXT_SIZES_40K, CONTEXT_SIZES_50K)) {
            val history = greyHistory(target)
            val ask1 = "第一轮：花生过敏还能吃什么"
            val ask2 = "第二轮：明天要不要带伞"
            val body1 = (history + UIMessage.user(ask1)).withRecallInjection(
                buildRecallInjection(memoryOn, ask1, false, VaryingStore("$RECALL_MARK 花生过敏要避开花生碎")),
            )
            val body2 = (history + UIMessage.user(ask2)).withRecallInjection(
                buildRecallInjection(memoryOn, ask2, false, VaryingStore("$RECALL_MARK 明天有雨要带伞")),
            )

            val prefix1 = CanonicalRequestBody.bodyJson(body1.dropLast(1))
            val prefix2 = CanonicalRequestBody.bodyJson(body2.dropLast(1))
            assertEquals("${target} 字符：两轮召回内容不同，system/历史前缀仍必须一致", prefix1, prefix2)
            assertFalse("${target} 字符：召回不得进前缀", prefix1.contains(RECALL_MARK))

            val last1 = CanonicalRequestBody.bodyJson(listOf(body1.last()))
            assertTrue("${target} 字符：本轮召回必须落在最后一条用户消息里", last1.contains("花生过敏要避开花生碎"))
            assertTrue(
                "${target} 字符：历史规模必须真的到量",
                history.sumOf { it.toText().length } >= target,
            )
        }
    }

    @Test
    fun `background gap of five and fifteen minutes does not move the prefix`() = runTest {
        val history = greyHistory(CONTEXT_SIZES_20K)
        val ask1 = "离开前的最后一问"
        // 切后台前实际发出去的那次请求：历史 + 带召回的最新一条用户消息，之后模型回了话。
        val sentBeforeHide = (history + UIMessage.user(ask1)).withRecallInjection(
            buildRecallInjection(memoryOn, ask1, false, VaryingStore("${RECALL_MARK} 旧内容")),
        )
        val afterAssistant = sentBeforeHide + UIMessage.assistant("旧回复")
        val beforeHideJson = CanonicalRequestBody.bodyJson(afterAssistant)

        val back5 = (afterAssistant + UIMessage.user("回来五分钟了，问新的")).withRecallInjection(
            buildRecallInjection(memoryOn, "回来五分钟了，问新的", false, VaryingStore("${RECALL_MARK} 新内容")),
        )
        val back15 = (afterAssistant + UIMessage.user("回来十五分钟了，问新的")).withRecallInjection(
            buildRecallInjection(memoryOn, "回来十五分钟了，问新的", false, VaryingStore("${RECALL_MARK} 又换了一次内容")),
        )

        // 回来后前缀 = 离开前那次请求 + 它自己的回复，必须逐字保留；后台整理改了记忆也不许回头改这段。
        assertEquals("5 分钟后：离开前的整段消息被改写了，缓存前缀就没了", beforeHideJson, CanonicalRequestBody.bodyJson(back5.dropLast(1)))
        assertEquals("15 分钟后：离开前的整段消息被改写了，缓存前缀就没了", beforeHideJson, CanonicalRequestBody.bodyJson(back15.dropLast(1)))
        assertTrue("本轮内容只许追加在最后一条消息", CanonicalRequestBody.bodyJson(back15.dropLast(1)).let { !it.contains("回来五分钟了，问新的") })
    }

    @Test
    fun `branch keeps the parent prefix up to the divergence point`() = runTest {
        val history = greyHistory(CONTEXT_SIZES_20K)
        val parentTail = listOf(UIMessage.user("父分支提问"), UIMessage.assistant("父分支回答"))
        val parent = history + parentTail
        val parentBody = parent.withRecallInjection(
            buildRecallInjection(memoryOn, "父分支提问", false, VaryingStore("${RECALL_MARK} 父分支内容")),
        )

        // 从父分支分叉：保留到分叉点，再走不同的新问题。
        val branchPoint = parentBody.size - 2
        val branch = parentBody.take(branchPoint) + listOf(UIMessage.user("分支里的新提问"))
        val branchBody = branch.withRecallInjection(
            buildRecallInjection(memoryOn, "分支里的新提问", false, VaryingStore("${RECALL_MARK} 分支内容")),
        )

        val parentPrefix = CanonicalRequestBody.bodyBytes(parentBody.take(branchPoint))
        val branchPrefix = CanonicalRequestBody.bodyBytes(branchBody.take(branchPoint))
        assertArrayEquals("分支点之前的字节必须与父分支完全一致", parentPrefix, branchPrefix)
        assertEquals("分叉点之前不含召回", false, CanonicalRequestBody.bodyJson(branchBody.take(branchPoint)).contains(RECALL_MARK))
    }

    @Test
    fun `memory off sends no recall payload and matches the no-memory body`() = runTest {
        val history = greyHistory(CONTEXT_SIZES_20K)
        val ask = "关闭记忆时的问题"
        val raw = history + UIMessage.user(ask)
        val withOff = raw.withRecallInjection(buildRecallInjection(memoryOff, ask, false, VaryingStore("$RECALL_MARK 不该出现")))

        assertEquals("关闭记忆时请求体必须与原始一致", CanonicalRequestBody.bodyJson(raw), CanonicalRequestBody.bodyJson(withOff))
        assertFalse("关闭记忆不得残留召回标记", CanonicalRequestBody.bodyJson(withOff).contains(RECALL_MARK))
    }

    @Test
    fun `serialized messages carry recall only in the latest user message`() = runTest {
        val history = greyHistory(CONTEXT_SIZES_40K)
        val ask = "序列化核查：我的咖啡习惯"
        val store = VaryingStore("${RECALL_MARK} 下午两点后不喝咖啡")
        val messages = (history + UIMessage.user(ask)).withRecallInjection(
            buildRecallInjection(memoryOn, ask, false, store),
        )

        val array = CanonicalRequestBody.messagesArray(messages)
        assertEquals("消息条数不得增减", history.size + 1, array.size)
        val roles = array.map { it.toString().substringAfter("\"role\":\"").substringBefore("\"") }
        assertEquals("system", roles.first())
        assertEquals("user", roles.last())
        val serialized = array.map { it.toString() }
        assertEquals("召回只能出现一次", 1, serialized.count { it.contains("下午两点后不喝咖啡") })
        assertTrue("召回必须落在最后一条消息", serialized.last().contains("下午两点后不喝咖啡"))
        serialized.dropLast(1).forEachIndexed { index, message ->
            assertFalse("第 $index 条消息不得含本轮召回", message.contains("下午两点后不喝咖啡"))
        }
    }

    /** 生成指定字符规模的历史：内容稳定、与召回无关。 */
    private fun greyHistory(targetChars: Int): List<UIMessage> {
        val messages = mutableListOf(UIMessage.system("稳定的系统人设与记忆工具规则，逐字不变。"))
        var i = 0
        while (messages.sumOf { it.toText().length } < targetChars) {
            messages += UIMessage.user("历史 $i：这条记录在多轮之间必须逐字不变。")
            messages += UIMessage.assistant("历史回复 $i：同样保持不变。")
            i++
        }
        return messages
    }
}
