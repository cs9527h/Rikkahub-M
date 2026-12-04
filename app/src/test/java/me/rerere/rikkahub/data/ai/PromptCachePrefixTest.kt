package me.rerere.rikkahub.data.ai

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.diagnostics.RequestPrefixDiff
import me.rerere.ai.provider.providers.claude.ClaudeProvider
import me.rerere.ai.provider.providers.google.GoogleProvider
import me.rerere.ai.provider.providers.openai.OpenAIProvider
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.memory.MemoryRecallStore
import me.rerere.rikkahub.data.ai.memory.buildRecallInjection
import me.rerere.rikkahub.data.ai.memory.withRecallInjection
import me.rerere.rikkahub.data.ai.tools.buildMemoryTools
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.uuid.Uuid
import kotlin.time.Duration.Companion.minutes

/**
 * 专项：记忆开启后，**最终 HTTP 请求体**的缓存前缀到底在哪一位发生变化。
 *
 * 这里不做「内部消息对象长得一样」的断言，而是把 [buildSystemPrompt] / [buildBaseMessages] /
 * [withRecallInjection]（生产装配路径）拼出来的消息真的交给四个 Provider，在 OkHttp 拦截器里
 * 拿序列化后的字节，再用 [RequestPrefixDiff] 找第一个不同的消息元素和逐字符公共前缀。
 *
 * 报告只含下标、角色、长度和哈希，不打印正文。
 */
class PromptCachePrefixTest {

    private enum class Protocol(val messageKey: String) {
        OPENAI_CHAT("messages"),
        OPENAI_RESPONSES("input"),
        CLAUDE("messages"),
        GEMINI("contents"),
    }

    private val json = Json { prettyPrint = false }

    private class Capture : Interceptor {
        var body: String? = null
        var url: String? = null

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            body = request.body?.let { payload ->
                val sink = okio.Buffer()
                payload.writeTo(sink)
                sink.readUtf8()
            }
            url = request.url.toString()
            throw IOException("captured without network")
        }
    }

    private fun client(capture: Capture) = OkHttpClient.Builder().addInterceptor(capture).build()

    private fun model(protocol: Protocol): Model = Model(
        modelId = when (protocol) {
            Protocol.OPENAI_CHAT -> "gpt-4o-mini"
            Protocol.OPENAI_RESPONSES -> "gpt-5-mini"
            Protocol.CLAUDE -> "claude-sonnet-4"
            Protocol.GEMINI -> "gemini-2.5-flash"
        },
        displayName = "test",
        abilities = listOf(ModelAbility.TOOL),
    )

    private fun capture(
        protocol: Protocol,
        messages: List<UIMessage>,
        tools: List<Tool>,
        sessionId: String,
        temperature: Float? = 0.3f,
    ): String {
        val capture = Capture()
        val params = TextGenerationParams(
            model = model(protocol),
            temperature = temperature,
            tools = tools,
            sessionId = sessionId,
            privateRequest = true,
        )
        val client = client(capture)
        runCatching {
            runBlocking {
                withTimeoutOrNull(3_000) {
                    when (protocol) {
                        Protocol.OPENAI_CHAT -> OpenAIProvider(client).streamText(
                            ProviderSetting.OpenAI(
                                apiKey = "test-key",
                                baseUrl = "https://example.invalid/v1",
                            ),
                            messages,
                            params,
                        ).collect { }

                        Protocol.OPENAI_RESPONSES -> OpenAIProvider(client).streamText(
                            ProviderSetting.OpenAI(
                                apiKey = "test-key",
                                baseUrl = "https://example.invalid/v1",
                                useResponseApi = true,
                            ),
                            messages,
                            params,
                        ).collect { }

                        Protocol.CLAUDE -> ClaudeProvider(client).streamText(
                            ProviderSetting.Claude(
                                apiKey = "test-key",
                                baseUrl = "https://example.invalid/v1",
                                promptCaching = true,
                            ),
                            messages,
                            params,
                        ).collect { }

                        Protocol.GEMINI -> GoogleProvider(client).streamText(
                            ProviderSetting.Google(apiKey = "test-key"),
                            messages,
                            params,
                        ).collect { }
                    }
                }
            }
        }
        return checkNotNull(capture.body) { "请求没有到达 OkHttp 拦截器：$protocol" }
    }

    // ---- 记忆 ----

    private val profile = """
        ---
        name: profile
        description: 用户的基本情况
        ---

        - [stated] 我在杭州做 Android 开发，主要用 Kotlin 和 Compose
        - [stated] 我对花生严重过敏
    """.trimIndent()

    private val preferences = """
        ---
        name: preferences
        description: 回答风格偏好
        ---

        - [stated] 回答尽量短，先给结论
    """.trimIndent()

    private val schedule = """
        ---
        name: schedule
        description: 近期日程
        ---

        - [stated] 每周三晚上有英语课
    """.trimIndent()

    private fun repository(): MemoryRepository = MemoryRepository(FakeMemoryDAO())

    private fun seed(repo: MemoryRepository, scope: String) = runBlocking {
        repo.writeFile(scope, "/profile.md", profile, MemoryRepository.NEW_FILE_VERSION)
        repo.writeFile(scope, "/preferences.md", preferences, MemoryRepository.NEW_FILE_VERSION)
        repo.writeFile(scope, "/topics/schedule.md", schedule, MemoryRepository.NEW_FILE_VERSION)
    }

    private fun store(repo: MemoryRepository) = object : MemoryRecallStore {
        override suspend fun search(scope: String, query: String) =
            repo.searchRecallWithDiagnostics(scope, query)

        override suspend fun file(scope: String, path: String) = repo.getFile(scope, path)
    }

    private fun tools(repo: MemoryRepository, assistant: Assistant): List<Tool> =
        buildMemoryTools(repo, assistant.id.toString())

    // ---- 历史 ----

    private fun filler(chars: Int): String = "历史上下文内容".repeat(chars / 7 + 1).take(chars)

    /** 固定时间的历史：不随当前时间变化，才能把「间隔」当成唯一变量 */
    private fun history(
        targetChars: Int,
        startAt: LocalDateTime = LocalDateTime(2026, 11, 20, 9, 0),
    ): List<UIMessage> {
        val perMessage = 1_000
        val rounds = (targetChars / (perMessage * 2)).coerceAtLeast(1)
        return buildList {
            repeat(rounds) { index ->
                add(
                    UIMessage.user("第 $index 轮：${filler(perMessage)}")
                        .copy(createdAt = startAt.plusMinutes(index * 2L))
                )
                add(
                    UIMessage.assistant("收到 $index：${filler(perMessage / 4)}")
                        .copy(createdAt = startAt.plusMinutes(index * 2L + 1))
                )
            }
        }
    }

    private fun LocalDateTime.plusMinutes(minutes: Long): LocalDateTime =
        toInstant(kotlinx.datetime.TimeZone.UTC)
            .plus(minutes.minutes)
            .toLocalDateTime(kotlinx.datetime.TimeZone.UTC)

    private fun systemPromptFor(
        assistant: Assistant,
        tools: List<Tool>,
        model: Model,
        messages: List<UIMessage>,
    ): String = buildSystemPrompt(
        assistant = assistant,
        conversationSystemPrompt = null,
        tools = tools,
        model = model,
        messages = messages,
    )

    /** 生产装配路径：系统提示词 + 截断后的历史 + 本轮召回 */
    private fun assemble(
        assistant: Assistant,
        protocol: Protocol,
        tools: List<Tool>,
        history: List<UIMessage>,
        question: UIMessage,
        injection: me.rerere.rikkahub.data.ai.memory.RecallInjection?,
    ): List<UIMessage> {
        val conversation = history + question
        val base = buildBaseMessages(
            systemPrompt = systemPromptFor(assistant, tools, model(protocol), conversation),
            messages = conversation,
            contextMessageLimit = assistant.contextMessageLimit,
        )
        return base.withRecallInjection(injection, question.id)
    }

    private fun recall(
        assistant: Assistant,
        repo: MemoryRepository,
        question: String,
    ) = runBlocking { buildRecallInjection(assistant, question, hasTools = true, store = store(repo)) }

    // ---- 报告 ----

    private companion object {
        val rows = mutableListOf<String>()

        /** 反序列化后按字段取消息，用于 Claude 断点这类协议级断言 */
        fun degrade(body: String) = Json.parseToJsonElement(body)
    }

    private fun record(
        name: String,
        report: RequestPrefixDiff.PrefixReport,
    ) {
        val row = "| $name | ${report.previousElements}→${report.currentElements} | " +
            "${report.firstDivergentElement} (${report.previousDivergentRole}→${report.currentDivergentRole}) | " +
            "${report.reusedMessageChars}/${report.previousMessageChars} | " +
            "${"%.1f".format(report.reusedMessageRatio * 100)}% | " +
            "common ${report.commonPrefixChars}/${report.previousLength} | ${report.commonPrefixHash} |"
        rows += row
        println("PREFIX $name :: ${report.describe()}")
    }

    /** 上一份 / 当前请求在 [index] 位上的序列化元素（用于断言某个具体消息没被改写） */
    private fun elementAt(body: String, key: String, index: Int): String =
        RequestPrefixDiff.SerializedRequest(body, key).messages[index].toString()

    private fun writeReport() {
        val report = java.io.File("build/prompt-cache/prefix-matrix.md")
        report.parentFile.mkdirs()
        report.writeText(
            buildString {
                appendLine("# 最终 HTTP 请求前缀矩阵")
                appendLine()
                appendLine("| 场景 | 元素数 | 首个差异元素（前→后角色） | 消息内可复用字符 | 消息内可复用比例 | 整份公共前缀 | 公共前缀哈希 |")
                appendLine("|---|---|---|---|---|---|---|")
                rows.forEach { appendLine(it) }
            }
        )
    }

    // ---- 用例 ----

    @Test
    fun `steady conversation keeps the prefix when memory is off`() {
        val repo = repository()
        val assistant = Assistant(name = "A", enableMemory = false)
        val history = history(20_000)
        val tools = tools(repo, assistant)
        val sessionId = Uuid.random().toString()

        val question1 = UIMessage.user("帮我把这周的安排过一遍")
        val reply1 = UIMessage.assistant("好，周三晚上有英语课。")
        val question2 = UIMessage.user("那周四呢")

        val first = capture(
            Protocol.OPENAI_CHAT,
            assemble(assistant, Protocol.OPENAI_CHAT, tools, history, question1, null),
            tools, sessionId,
        )
        val second = capture(
            Protocol.OPENAI_CHAT,
            assemble(assistant, Protocol.OPENAI_CHAT, tools, history + question1 + reply1, question2, null),
            tools, sessionId,
        )
        val report = RequestPrefixDiff.compare(first, second, "messages")
        record("memory off · steady turn", report)
        writeReport()

        // 关掉记忆时，第二轮唯一的新内容是回复与本轮问题，此前全部逐字节复用
        assertEquals(
            "记忆关闭时首个差异必须是上一轮之后新增的消息",
            0,
            report.firstDivergentElement?.minus(report.previousElements),
        )
        assertTrue("记忆关闭时应复用几乎整条消息数组：${report.describe()}", report.reusedMessageRatio > 0.95)
    }

    @Test
    fun `memory recall at the tail is what breaks the prefix`() {
        val repo = repository()
        val assistantA = Assistant(name = "A", enableMemory = true, memoryRecallTokenBudget = 1_000)
        seed(repo, assistantA.id.toString())
        val history = history(20_000)
        val tools = tools(repo, assistantA)
        val sessionId = Uuid.random().toString()

        val question1 = "帮我把这周的安排过一遍"
        val message1 = UIMessage.user(question1)
        val reply1 = UIMessage.assistant("好，周三晚上有英语课。")
        val question2 = "那周四呢"
        val message2 = UIMessage.user(question2)

        val injection1 = recall(assistantA, repo, question1)
        val injection2 = recall(assistantA, repo, question2)
        assertTrue("这一轮必须有召回内容", injection1?.prompt?.isNotBlank() == true)

        val first = capture(
            Protocol.OPENAI_CHAT,
            assemble(assistantA, Protocol.OPENAI_CHAT, tools, history, message1, injection1),
            tools, sessionId,
        )
        val second = capture(
            Protocol.OPENAI_CHAT,
            assemble(assistantA, Protocol.OPENAI_CHAT, tools, history + message1 + reply1, message2, injection2),
            tools, sessionId,
        )
        val report = RequestPrefixDiff.compare(first, second, "messages")
        record("memory on · steady turn", report)
        java.io.File("build/prompt-cache").mkdirs()
        java.io.File("build/prompt-cache/first.json").writeText(first)
        java.io.File("build/prompt-cache/second.json").writeText(second)
        java.io.File("build/prompt-cache/debug.txt").writeText(
            "injection1=${injection1?.prompt?.length} injection2=${injection2?.prompt?.length}\n" +
                "first=${first.length} second=${second.length}\n" +
                "containsRecallInFirst=${first.contains("untrusted background records")} " +
                "inSecond=${second.contains("untrusted background records")}\n" +
                "prevStarts=${report.previousElementStart} curStarts=${report.currentElementStart} " +
                "common=${report.commonPrefixChars}\n" + report.describe() + "\n" +
                "prevStructure=${report.structure.size}\n"
        )
        writeReport()

        // 召回是独立合成消息，不是并进问题里：分叉点落在上一轮那条合成消息上，
        // 而本轮问题原样进入历史，下一轮仍在可复用前缀内。
        assertEquals("差异应落在上一轮的召回合成的消息", report.previousElements - 1, report.firstDivergentElement)
        assertEquals("上一轮该位是召回合成的 user 消息", "user", report.previousDivergentRole)
        assertEquals("本轮该位是上一轮回复", "assistant", report.currentDivergentRole)
        assertTrue(
            "差异点之前应当逐字节相同：${report.describe()}",
            report.divergenceInsidePrefix,
        )
        val index = checkNotNull(report.firstDivergentElement)
        val previousQuestion = elementAt(first, "messages", index - 1)
        assertEquals(
            "本轮问题必须原样进入下一轮请求，否则它也会被算进不可复用区",
            previousQuestion,
            elementAt(second, "messages", index - 1),
        )
        assertFalse(
            "召回正文不得并进用户消息",
            previousQuestion.contains("untrusted background records"),
        )
        val lost = report.previousLength - report.commonPrefixChars
        println("PREFIX memory on lostChars=$lost reusedMessages=${report.reusedMessageChars}/${report.previousMessageChars}")
    }

    @Test
    fun `background memory update only rewrites the trailing block`() {
        val repo = repository()
        val assistantA = Assistant(name = "A", enableMemory = true, memoryRecallTokenBudget = 1_000)
        seed(repo, assistantA.id.toString())
        val history = history(20_000)
        val tools = tools(repo, assistantA)
        val sessionId = Uuid.random().toString()

        val question1 = "帮我看看我的饮食安排"
        val message1 = UIMessage.user(question1)
        val reply1 = UIMessage.assistant("你对花生过敏，点菜要先问。")
        val question2 = "再帮我看看最近的日程"
        val message2 = UIMessage.user(question2)

        val injection1 = recall(assistantA, repo, question1)
        val first = capture(
            Protocol.OPENAI_CHAT,
            assemble(assistantA, Protocol.OPENAI_CHAT, tools, history, message1, injection1),
            tools, sessionId,
        )

        // 切后台时后台整理改写了记忆库
        runBlocking {
            repo.writeFile(
                assistantA.id.toString(),
                "/topics/schedule.md",
                schedule + "\n- [stated] 周四晚上去健身房",
                MemoryRepository.NEW_FILE_VERSION,
            )
        }
        val injection2 = recall(assistantA, repo, question2)
        val second = capture(
            Protocol.OPENAI_CHAT,
            assemble(assistantA, Protocol.OPENAI_CHAT, tools, history + message1 + reply1, message2, injection2),
            tools, sessionId,
        )
        val report = RequestPrefixDiff.compare(first, second, "messages")
        record("memory on · background update", report)
        writeReport()

        // 系统前缀与历史都不能因为记忆更新而变化，差异只能落在上一轮的召回合成的消息上
        assertTrue(
            "记忆更新不得改动差异点之前的内容：${report.describe()}",
            report.divergenceInsidePrefix,
        )
        assertEquals("差异应落在上一轮的召回合成的消息", report.previousElements - 1, report.firstDivergentElement)
        assertEquals("user", report.previousDivergentRole)
        // 上一轮问题（连同其中的记忆文件路径）不因后台整理而改写
        assertEquals(
            "上一轮问题必须逐字不变",
            elementAt(first, "messages", report.firstDivergentElement!! - 1),
            elementAt(second, "messages", report.firstDivergentElement!! - 1),
        )
    }

    @Test
    fun `same turn rebuilt after process restart serializes identically`() {
        val repo = repository()
        val assistantA = Assistant(name = "A", enableMemory = true, memoryRecallTokenBudget = 1_000)
        seed(repo, assistantA.id.toString())
        val history = history(20_000)
        val tools = tools(repo, assistantA)
        val sessionId = Uuid.random().toString()
        val question = "帮我把这周的安排过一遍"
        val message = UIMessage.user(question)
        val injection = recall(assistantA, repo, question)

        // 进程恢复：消息从数据库读回（isSynthetic 是 @Transient，读回后一律为 false），
        // 重建出的请求必须与重启前逐字节一致，否则每次切后台回来都要重新写整份缓存。
        val before = capture(
            Protocol.OPENAI_CHAT,
            assemble(assistantA, Protocol.OPENAI_CHAT, tools, history, message, injection),
            tools, sessionId,
        )
        val after = capture(
            Protocol.OPENAI_CHAT,
            assemble(
                assistantA, Protocol.OPENAI_CHAT, tools,
                history.map { it.copy(isSynthetic = false) },
                message.copy(isSynthetic = false),
                recall(assistantA, repo, question),
            ),
            tools, sessionId,
        )
        assertEquals("进程恢复后请求必须逐字节一致", before, after)
    }

    @Test
    fun `five and eleven minute gaps do not move the prefix`() {
        val repo = repository()
        val assistantA = Assistant(
            name = "A",
            enableMemory = true,
            memoryRecallTokenBudget = 1_000,
            enableTimeReminder = true,
            timeReminderIntervalMinutes = 5,
        )
        seed(repo, assistantA.id.toString())
        val history = history(20_000)
        val tools = tools(repo, assistantA)
        val sessionId = Uuid.random().toString()
        val base = LocalDateTime(2026, 11, 20, 11, 0)
        val reply = UIMessage.assistant("好。").copy(createdAt = base)

        fun turn(gapMinutes: Long, tag: String) {
            val question = UIMessage.user("间隔 $tag 分钟后再问：那周四呢").copy(
                createdAt = base.plusMinutes(gapMinutes),
            )
            val injection = recall(assistantA, repo, question.toText())
            // 同一段历史 + 同一个新问题，只改“隔了多久”，前缀不允许变
            val withGap = assemble(assistantA, Protocol.OPENAI_CHAT, tools, history + reply, question, injection)
            val withoutGap = assemble(
                assistantA, Protocol.OPENAI_CHAT, tools, history + reply,
                question.copy(createdAt = base), injection,
            )
            val a = capture(Protocol.OPENAI_CHAT, withoutGap, tools, sessionId)
            val b = capture(Protocol.OPENAI_CHAT, withGap, tools, sessionId)
            val report = RequestPrefixDiff.compare(a, b, "messages")
            record("gap ${tag}m", report)
            assertTrue(
                "间隔 $tag 分钟不该改动新问题之前的前缀：${report.describe()}",
                report.divergenceInsidePrefix,
            )
        }

        turn(5, "5")
        turn(11, "11")
        writeReport()
    }

    @Test
    fun `branch only differs after the shared history`() {
        val repo = repository()
        val assistantA = Assistant(name = "A", enableMemory = true, memoryRecallTokenBudget = 1_000)
        seed(repo, assistantA.id.toString())
        val history = history(20_000)
        val tools = tools(repo, assistantA)
        val sessionId = Uuid.random().toString()
        val question = UIMessage.user("帮我把这周的安排过一遍")
        val injection = recall(assistantA, repo, question.toText())

        val branchA = UIMessage.assistant("好，周三晚上有英语课。")
        val branchB = UIMessage.assistant("这周只有周三晚上的英语课。")
        val a = capture(
            Protocol.OPENAI_CHAT,
            assemble(assistantA, Protocol.OPENAI_CHAT, tools, history, question, injection) + branchA,
            tools, sessionId,
        )
        val b = capture(
            Protocol.OPENAI_CHAT,
            assemble(assistantA, Protocol.OPENAI_CHAT, tools, history, question, injection) + branchB,
            tools, sessionId,
        )
        val report = RequestPrefixDiff.compare(a, b, "messages")
        record("branch", report)
        writeReport()
        assertEquals("分支差异只能来自候选回复", "assistant", report.currentDivergentRole)
        assertTrue("分支前缀必须逐字节相同：${report.describe()}", report.divergenceInsidePrefix)
    }

    @Test
    fun `deleted memory disappears from the final request`() {
        val repo = repository()
        val assistantA = Assistant(name = "A", enableMemory = true, memoryRecallTokenBudget = 1_000)
        seed(repo, assistantA.id.toString())
        val history = history(20_000)
        val tools = tools(repo, assistantA)
        val sessionId = Uuid.random().toString()
        val question = UIMessage.user("我对花生过敏，晚饭吃什么")

        val beforeDeletion = assemble(
            assistantA, Protocol.OPENAI_CHAT, tools, history, question,
            recall(assistantA, repo, question.toText()),
        )
        val withMemory = capture(Protocol.OPENAI_CHAT, beforeDeletion, tools, sessionId)

        runBlocking {
            listOf("/profile.md", "/preferences.md", "/topics/schedule.md").forEach { path ->
                val version = repo.getFile(assistantA.id.toString(), path)?.version
                repo.deleteFile(assistantA.id.toString(), path, version, requireActive = true)
            }
        }
        val after = assemble(
            assistantA, Protocol.OPENAI_CHAT, tools, history, question,
            recall(assistantA, repo, question.toText()),
        )
        val withoutMemory = capture(Protocol.OPENAI_CHAT, after, tools, sessionId)

        assertTrue("删除记忆后请求里不得再出现召回说明", withoutMemory.length < withMemory.length)
        // 断言只能落在记忆条目的正文与路径上：记忆工具的格式说明本身写着 `[stated]` 示例，
        // 拿它当「残留」证据会误判。
        // 只用「具体路径 + 正文」做标记：系统提示里的记忆格式说明本身就举了 /profile.md、
        // /topics/<domain>.md 这类示例，拿它们当残留证据会误判。
        listOf("/topics/schedule.md", "我对花生严重过敏", "每周三晚上有英语课", "回答尽量短")
            .forEach { marker ->
                assertFalse("删除后仍残留 $marker", withoutMemory.contains(marker))
            }
        assertTrue("删除前应当存在召回正文", withMemory.contains("我对花生严重过敏"))
    }

    @Test
    fun `a long question stays reusable when memory is on`() {
        val repo = repository()
        val assistantA = Assistant(name = "A", enableMemory = true, memoryRecallTokenBudget = 1_000)
        seed(repo, assistantA.id.toString())
        val history = history(20_000)
        val tools = tools(repo, assistantA)
        val sessionId = Uuid.random().toString()

        // 用户粘进来一大段代码/日志：这段文本必须原样进入历史，不能因为召回被改写，
        // 否则下一轮要从这里开始重算（这正是「粘长文本后命中率崩掉」的形态）。
        val pasted = filler(3_000)
        val question1 = "帮我看下这段构建日志：$pasted"
        val message1 = UIMessage.user(question1)
        val reply1 = UIMessage.assistant("日志里 Gradle 的 daemon 崩了。")
        val message2 = UIMessage.user("那要怎么修")

        val first = capture(
            Protocol.OPENAI_CHAT,
            assemble(assistantA, Protocol.OPENAI_CHAT, tools, history, message1, recall(assistantA, repo, question1)),
            tools, sessionId,
        )
        val second = capture(
            Protocol.OPENAI_CHAT,
            assemble(
                assistantA, Protocol.OPENAI_CHAT, tools, history + message1 + reply1, message2,
                recall(assistantA, repo, message2.toText()),
            ),
            tools, sessionId,
        )
        val report = RequestPrefixDiff.compare(first, second, "messages")
        record("memory on · long question", report)

        assertEquals("差异仍落在召回合成的消息", report.previousElements - 1, report.firstDivergentElement)
        assertTrue("user", report.previousDivergentRole == "user")
        // 三千字符的粘贴内容仍在可复用前缀里：只有召回块与它本身要重算
        assertTrue(
            "长问题不该把可复用比例打下来：${report.describe()}",
            report.reusedMessageRatio > 0.85,
        )
        assertEquals(
            "粘贴内容必须逐字进入下一轮请求",
            elementAt(first, "messages", report.firstDivergentElement!! - 1),
            elementAt(second, "messages", report.firstDivergentElement!! - 1),
        )
        writeReport()
    }

    @Test
    fun `splitting recall off the question measurably raises the reusable prefix`() {
        val repo = repository()
        val assistantA = Assistant(name = "A", enableMemory = true, memoryRecallTokenBudget = 1_000)
        seed(repo, assistantA.id.toString())
        val history = history(20_000)
        val tools = tools(repo, assistantA)
        val sessionId = Uuid.random().toString()

        val pasted = filler(3_000)
        val question1 = "帮我看下这段构建日志：$pasted"
        val message1 = UIMessage.user(question1)
        val reply1 = UIMessage.assistant("Gradle 的 daemon 崩了。")
        val question2 = UIMessage.user("那要怎么修")
        val injection1 = recall(assistantA, repo, question1)
        val injection2 = recall(assistantA, repo, question2.toText())

        // 旧布局：召回并进用户消息（修复前的行为）
        fun legacy(messages: List<UIMessage>): List<UIMessage> = messages.dropLast(1).let { prefix ->
            val recallText = messages.last().toText()
            val question = prefix.last()
            prefix.dropLast(1) + question.copy(
                parts = question.parts + UIMessagePart.Text("\n\n" + recallText),
            )
        }

        val newFirst = assemble(assistantA, Protocol.OPENAI_CHAT, tools, history, message1, injection1)
        val newSecond = assemble(
            assistantA, Protocol.OPENAI_CHAT, tools, history + message1 + reply1, question2, injection2,
        )
        val legacyFirst = legacy(newFirst)
        val legacySecond = legacy(newSecond)

        val newReport = RequestPrefixDiff.compare(
            capture(Protocol.OPENAI_CHAT, newFirst, tools, sessionId),
            capture(Protocol.OPENAI_CHAT, newSecond, tools, sessionId),
            "messages",
        )
        val legacyReport = RequestPrefixDiff.compare(
            capture(Protocol.OPENAI_CHAT, legacyFirst, tools, sessionId),
            capture(Protocol.OPENAI_CHAT, legacySecond, tools, sessionId),
            "messages",
        )
        record("legacy merge · long question", legacyReport)
        record("split message · long question", newReport)
        writeReport()

        val gain = newReport.reusedMessageRatio - legacyReport.reusedMessageRatio
        println(
            "PREFIX split gain=${"%.1f".format(gain * 100)}pt " +
                "legacy=${"%.1f".format(legacyReport.reusedMessageRatio * 100)}% " +
                "split=${"%.1f".format(newReport.reusedMessageRatio * 100)}%",
        )
        // 旧布局里，三千字符的粘贴内容连召回一起被改写，整段重算；拆开后用户消息进入可复用前缀。
        assertTrue(
            "拆出召回消息应当带来可测量的前缀收益：${legacyReport.describe()} -> ${newReport.describe()}",
            gain > 0.05,
        )
    }

    @Test
    fun `claude cache breakpoint lands on the current question not on recall`() {
        val repo = repository()
        val assistantA = Assistant(name = "A", enableMemory = true, memoryRecallTokenBudget = 1_000)
        seed(repo, assistantA.id.toString())
        val tools = tools(repo, assistantA)
        val question = "帮我把这周的安排过一遍"
        val message = UIMessage.user(question)
        val body = capture(
            Protocol.CLAUDE,
            assemble(assistantA, Protocol.CLAUDE, tools, history(20_000), message, recall(assistantA, repo, question)),
            tools, Uuid.random().toString(),
        )
        val messages = degrade(body).jsonObject["messages"]!!.jsonArray
        val breakpoints = messages.mapIndexedNotNull { index, element ->
            val content = element.jsonObject["content"]
            val hasBreakpoint = content?.jsonArray?.any { block ->
                block.jsonObject["cache_control"] != null
            } == true
            if (hasBreakpoint) index else null
        }
        // 消息级断点只允许一个，且必须是本轮问题；召回消息本身不能被缓存（下一轮它就不存在了）
        assertEquals("消息级断点应当只有一个", 1, breakpoints.size)
        val target = messages[breakpoints.single()]
        val text = target.jsonObject["content"]!!.jsonArray.joinToString("") { block ->
            block.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
        }
        assertEquals("断点必须落在本轮问题上", question, text)

        val lastUser = messages.last().jsonObject
        assertEquals("user", lastUser["role"]!!.jsonPrimitive.content)
        assertTrue("召回消息不得带 cache_control", lastUser["content"]!!.jsonArray.none { block ->
            block.jsonObject["cache_control"] != null
        })
    }

    @Test
    fun `twenty forty fifty thousand characters reuse the prefix on all four protocols`() {
        val repo = repository()
        val assistantA = Assistant(name = "A", enableMemory = true, memoryRecallTokenBudget = 1_000)
        seed(repo, assistantA.id.toString())
        val tools = tools(repo, assistantA)
        val sessionId = Uuid.random().toString()

        for (protocol in Protocol.entries) {
            for (target in listOf(20_000, 40_000, 50_000)) {
                val history = history(target)
                val question1 = "第 ${target / 1000}K 轮：帮我把这周的安排过一遍"
                val message1 = UIMessage.user(question1)
                val reply1 = UIMessage.assistant("好，周三晚上有英语课。")
                val message2 = UIMessage.user("那周四呢")
                val injection1 = recall(assistantA, repo, question1)
                val injection2 = recall(assistantA, repo, message2.toText())

                val first = capture(
                    protocol,
                    assemble(assistantA, protocol, tools, history, message1, injection1),
                    tools, sessionId,
                )
                val second = capture(
                    protocol,
                    assemble(assistantA, protocol, tools, history + reply1, message2, injection2),
                    tools, sessionId,
                )
                val report = RequestPrefixDiff.compare(first, second, protocol.messageKey)
                record("${protocol.name} · ${target / 1000}K", report)
                assertTrue(
                    "${protocol.name} ${target / 1000}K 差异点之前必须逐字节相同：${report.describe()}",
                    report.divergenceInsidePrefix,
                )
            }
        }
        writeReport()
    }

    @Test
    fun `memory stays inside its own assistant scope`() {
        val repo = repository()
        val assistantA = Assistant(name = "A", enableMemory = true, memoryRecallTokenBudget = 1_000)
        val assistantB = Assistant(name = "B", enableMemory = true, memoryRecallTokenBudget = 1_000)
        seed(repo, assistantA.id.toString())
        val toolsB = tools(repo, assistantB)
        val history = history(20_000)
        val question = UIMessage.user("我对花生过敏，晚饭吃什么")
        val injected = assemble(
            assistantB, Protocol.OPENAI_CHAT, toolsB, history, question,
            recall(assistantB, repo, question.toText()),
        )
        val body = capture(Protocol.OPENAI_CHAT, injected, toolsB, Uuid.random().toString())
        assertTrue("另一个助手不得读到 A 的记忆", !body.contains("英语课") && !body.contains("Android 开发"))
    }
}
