package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.test.runTest
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.MemoryFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.uuid.Uuid

/**
 * 2.2.4 连续性验收矩阵：用合成数据走真实装配路径，检查「最终请求里会出现什么」。
 *
 * 这组样本在实现完成后固定下来，不参与阈值调参；覆盖学习任务、项目进度、简短问候、
 * 立即切换、人格隔离、删除纠正、换话题、重启、缓存前缀和记忆不足十种情形。
 * 真实模型行为与真实服务商缓存命中需要 API 凭据，不在本用例的证明范围内。
 */
class ContinuityAcceptanceMatrixTest {

    private val assistant = Assistant(name = "Mate", enableMemory = true, memoryRecallTokenBudget = 2_000)
    private val scope = assistant.id.toString()

    private fun file(path: String, content: String, updatedAt: Long = NOW) = MemoryFile(
        path = path,
        content = content.trimIndent(),
        updatedAt = updatedAt,
    )

    private class Store(var files: Map<String, MemoryFile> = emptyMap()) : MemoryRecallStore {
        var searchResult: List<MemoryFile> = emptyList()
        var reads = 0

        override suspend fun search(scope: String, query: String): RecallResult {
            reads++
            return RecallResult(searchResult, searchResult.size, 0, query, broad = false, filterReasons = emptyMap())
        }

        override suspend fun file(scope: String, path: String) = files[path].also { reads++ }

        override suspend fun list(scope: String, prefix: String, limit: Int) =
            files.values.filter { it.path.startsWith(prefix) }.sortedBy { it.path }.take(limit)
    }

    private class Recent(private val threads: List<RecentThread>) : RecentThreadSource {
        override suspend fun recentThreads(
            assistantId: Uuid,
            excludeConversationId: Uuid,
            since: Long,
            limit: Int,
        ) = threads.filter { it.assistantId == assistantId && it.updatedAt >= since }.take(limit)
    }

    private fun thread(
        title: String,
        lastUser: String,
        lastAssistant: String,
        at: Long = NOW,
        assistantId: Uuid = assistant.id,
        workspaceId: String? = null,
        consolidated: Boolean = false,
    ) = RecentThread(
        assistantId = assistantId,
        conversationId = Uuid.random(),
        title = title,
        updatedAt = at,
        workspaceId = workspaceId,
        consolidated = consolidated,
        messages = listOf(
            RecentThreadMessage("user", lastUser),
            RecentThreadMessage("assistant", lastAssistant),
        ),
    )

    private suspend fun build(
        query: String,
        store: Store,
        recent: RecentThreadSource? = null,
        conversationId: Uuid = Uuid.random(),
        assistant: Assistant = this.assistant,
    ) = buildContinuityInjection(
        assistant = assistant,
        query = query,
        hasTools = false,
        store = store,
        conversationId = conversationId,
        recentSource = recent,
    )

    private val rows = mutableListOf<String>()

    private fun record(name: String, passed: Boolean, detail: String) {
        rows += "| $name | ${if (passed) "通过" else "失败"} | $detail |"
        assertTrue("$name：$detail", passed)
    }

    private fun writeReport() {
        val report = File("build/reports/memory-continuity/acceptance-matrix.md")
        report.parentFile.mkdirs()
        report.writeText(
            buildString {
                appendLine("# 2.2.4 连续性验收矩阵")
                appendLine()
                appendLine("| 场景 | 结果 | 证据 |")
                appendLine("|---|---|---|")
                rows.forEach { appendLine(it) }
                appendLine()
                appendLine("真实模型行为、真实服务商缓存命中未在本地验证；本表只证明最终请求装配。")
            }
        )
    }

    @Test
    fun `long-term learning task can be resumed without re-asking the basics`() = runTest {
        val store = Store(
            mapOf(
                "/profile.md" to file("/profile.md", """
                    ---
                    name: profile
                    ---

                    - [stated] 我在学日语，目标是明年考 N2，目前刚过 N4 语法
                """),
                "/preferences.md" to file("/preferences.md", """
                    ---
                    name: preferences
                    ---

                    - [stated] 学习时先给一个例句，再解释语法
                """),
            )
        )
        val recent = Recent(
            listOf(
                thread(
                    title = "日语 N4 语法复习",
                    lastUser = "今天把て形和た形过一遍",
                    lastAssistant = "好，先看三个例句",
                )
            )
        )
        val continuity = checkNotNull(build("今天继续学习吧", store, recent))
        val prompt = continuity.prompt
        record(
            "1 长期学习任务",
            continuity.recent != null && prompt.contains("て形") && prompt.contains("刚过 N4") && prompt.contains("先给一个例句"),
            "带上了学习进度、上次内容与学习习惯",
        )
        writeReport()
    }

    @Test
    fun `project progress refers to the ongoing project and its current state`() = runTest {
        val store = Store(
            mapOf(
                "/areas/rikkahub.md" to file("/areas/rikkahub.md", """
                    ---
                    name: rikkahub
                    title: Rikkahub-M
                    ---

                    - [stated] 2.2.4 正在做跨会话连续性，验收还没过
                """),
            )
        )
        val recent = Recent(
            listOf(
                thread(
                    title = "Rikkahub-M 2.2.4 验收",
                    lastUser = "先补四协议请求体测试",
                    lastAssistant = "已经补上，等 CI",
                )
            )
        )
        val continuity = checkNotNull(build("目前进度怎么样？", store, recent))
        record(
            "2 长期项目进度",
            continuity.prompt.contains("2.2.4 正在做跨会话连续性") &&
                continuity.prompt.contains("先补四协议请求体测试") &&
                !continuity.prompt.contains("ambiguous"),
            "项目状态与最近动作都在，单一任务不标歧义",
        )
        writeReport()
    }

    @Test
    fun `a short greeting keeps the persona and preferences but does not recite old events`() = runTest {
        val store = Store(
            mapOf(
                "/profile.md" to file("/profile.md", "- [stated] 我是做 Android 开发的"),
                "/preferences.md" to file("/preferences.md", "- [stated] 不要用敬语，直接说结论"),
            )
        )
        val recent = Recent(listOf(thread("上周的旅行计划", "订了大理的酒店", "好的")))
        val continuity = checkNotNull(build("你好", store, recent))
        record(
            "3 简短问候",
            continuity.recent == null &&
                continuity.prompt.contains("不要用敬语") &&
                continuity.prompt.contains("Android"),
            "只带稳定认知，不主动翻旧事",
        )
        writeReport()
    }

    @Test
    fun `switching to a new conversation immediately bridges the unfinished turn`() = runTest {
        val store = Store(
            mapOf("/preferences.md" to file("/preferences.md", "- [stated] 回答短一点"))
        )
        val recent = Recent(
            listOf(
                thread(
                    title = "刚结束的排查",
                    lastUser = "构建在模拟器用例上失败了，先看哪个日志",
                    lastAssistant = "先看 connected 测试的失败类名",
                    at = NOW - 60_000,
                    consolidated = false,
                )
            )
        )
        val continuity = checkNotNull(build("刚才那个问题怎么解决？", store, recent))
        record(
            "4 立即切换且整理未完成",
            continuity.recent != null && continuity.prompt.contains("connected 测试"),
            "不等待自动整理也能接上上一轮",
        )
        writeReport()
    }

    @Test
    fun `two assistants keep separate personas and memories`() = runTest {
        val other = Assistant(name = "Other", enableMemory = true)
        val store = Store(
            mapOf(
                "/preferences.md" to file("/preferences.md", "- [stated] 只对 Mate 说的偏好"),
            )
        )
        val foreign = Recent(listOf(thread("Other 的私聊", "这是另一个助手的内容", "收到", assistantId = other.id)))
        val continuity = checkNotNull(build("继续", store, foreign))
        record(
            "5 人格与记忆隔离",
            continuity.recent == null && continuity.prompt.contains("只对 Mate 说的偏好"),
            "另一个助手的会话没有进入当前请求",
        )
        // 同一份文件名在另一个助手的库里是另一条数据，这里用空库证明不会串读
        val otherStore = Store(emptyMap())
        val otherView = build("继续", otherStore, Recent(emptyList()), assistant = other)
        record(
            "5b 另一个助手无记忆",
            otherView == null,
            "没有可信记忆时不借用别人的库",
        )
        writeReport()
    }

    @Test
    fun `deleting or correcting a memory takes effect on the next turn`() = runTest {
        val allergy = file("/topics/food.md", "- [stated] 我对花生严重过敏")
        val store = Store(mapOf("/topics/food.md" to allergy))
        store.searchResult = listOf(allergy)
        val before = checkNotNull(build("我对什么过敏", store))
        assertTrue(before.prompt.contains("花生"))
        // 用户删除：文件从可见集合里消失，检索结果也为空
        store.files = emptyMap()
        store.searchResult = emptyList()
        val after = build("我对什么过敏", store)
        record(
            "6 删除与纠正",
            after == null,
            "删除后下一轮不再注入被删内容",
        )
        writeReport()
    }

    @Test
    fun `an explicit topic change is respected`() = runTest {
        val store = Store(
            mapOf("/preferences.md" to file("/preferences.md", "- [stated] 先给结论"))
        )
        val recent = Recent(
            listOf(thread("厨房装修", "瓷砖选灰色还是白色", "灰色更耐脏"))
        )
        val continuity = checkNotNull(build("推荐一部适合周末看的电影", store, recent))
        record(
            "7 主动换话题",
            continuity.recent == null,
            "没有被拉回装修话题",
        )
        writeReport()
    }

    @Test
    fun `restarting the app rebuilds the same core card deterministically`() = runTest {
        val store = Store(
            mapOf(
                "/preferences.md" to file("/preferences.md", "- [stated] 用中文回答"),
                "/profile.md" to file("/profile.md", "- [stated] 住在泰州"),
                "/areas/a.md" to file("/areas/a.md", "- [stated] 在写 2.2.4"),
                "/areas/b.md" to file("/areas/b.md", "- [stated] 在准备考试"),
            )
        )
        val first = checkNotNull(build("你好", store))
        val second = checkNotNull(build("你好", Store(store.files)))
        record(
            "8 应用重启",
            first.core?.prompt == second.core?.prompt,
            "同样的文件产生逐字相同的核心层",
        )
        writeReport()
    }

    @Test
    fun `the cacheable prefix stays identical while only the tail changes`() = runTest {
        val store = Store(
            mapOf("/preferences.md" to file("/preferences.md", "- [stated] 先给结论"))
        )
        val question1 = UIMessage.user("你好")
        val reply1 = UIMessage.assistant("你好，有什么要处理的？")
        val history = listOf(UIMessage.system("固定人格"), question1, reply1)
        val question2 = UIMessage.user("继续吧")
        val first = history.withContinuityInjection(checkNotNull(build("你好", store)), question1.id)
        val second = (history + question2).withContinuityInjection(
            checkNotNull(build("继续吧", store)),
            question2.id,
        )
        // 合成消息只存在于当轮请求，不写回历史；两轮真正共享的前缀是系统消息与第一条用户原文
        val sharedPrefix = minOf(first.size, second.size).coerceAtMost(2)
        record(
            "9 缓存前缀稳定",
            first.take(sharedPrefix) == second.take(sharedPrefix) &&
                first.any { it.isSynthetic } && second.last().isSynthetic,
            "系统与历史逐字不变，变化只在当轮合成消息",
        )
        writeReport()
    }

    @Test
    fun `no reliable history means no invented familiarity`() = runTest {
        val store = Store()
        val continuity = build("你好", store, Recent(emptyList()))
        record(
            "10 记忆不足",
            continuity == null,
            "没有可信记忆时不注入、不假装认识用户",
        )
        writeReport()
    }

    @Test
    fun `a vague continue with several recent threads is marked ambiguous`() = runTest {
        val store = Store(
            mapOf("/preferences.md" to file("/preferences.md", "- [stated] 先给结论"))
        )
        val recent = Recent(
            listOf(
                thread("项目 A 的发布", "A 的签名怎么配", "用原证书", at = NOW - 60_000),
                thread("项目 B 的课件", "B 的第三章还没写完", "继续写", at = NOW - 120_000),
            )
        )
        val continuity = checkNotNull(build("继续", store, recent))
        record(
            "11 多任务歧义",
            continuity.recent != null && continuity.recent.prompt.contains("ambiguous"),
            "带出两段候选并明确标歧义，交给模型确认而不是猜",
        )
        writeReport()
    }

    @Test
    fun `the total injection never exceeds the configured budget even with long files`() = runTest {
        val long = "- [stated] " + "很长的条目".repeat(400)
        val store = Store(
            mapOf(
                "/preferences.md" to file("/preferences.md", long),
                "/profile.md" to file("/profile.md", long),
                "/areas/a.md" to file("/areas/a.md", long),
            )
        )
        store.searchResult = listOf(file("/topics/big.md", long))
        val tight = assistant.copy(memoryRecallTokenBudget = 500)
        val continuity = checkNotNull(build("继续", store, Recent(listOf(thread("t", "x", "y"))), assistant = tight))
        record(
            "12 预算上限",
            continuity.tokens <= 500,
            "实际 ${continuity.tokens} Token，未突破用户配置",
        )
        writeReport()
    }

    private companion object {
        val NOW = System.currentTimeMillis()
    }
}
