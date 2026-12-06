package me.rerere.rikkahub.data.ai

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.providers.claude.ClaudeProvider
import me.rerere.ai.provider.providers.google.GoogleProvider
import me.rerere.ai.provider.providers.openai.OpenAIProvider
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.ai.memory.MemoryRecallStore
import me.rerere.rikkahub.data.ai.memory.RecallResult
import me.rerere.rikkahub.data.ai.memory.RecentThread
import me.rerere.rikkahub.data.ai.memory.RecentThreadMessage
import me.rerere.rikkahub.data.ai.memory.RecentThreadSource
import me.rerere.rikkahub.data.ai.memory.buildContinuityInjection
import me.rerere.rikkahub.data.ai.memory.withContinuityInjection
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.uuid.Uuid

/**
 * 四协议最终请求体里的连续性层：核心关系、近期衔接和动态召回都必须出现在
 * **本轮用户原文之后**，系统提示词与历史一条都不改。
 *
 * 这里抓的是 OkHttp 拦截器里的序列化字节，不是内部消息对象。
 */
class ContinuityProtocolTest {

    private enum class Protocol(val messageKey: String) {
        OPENAI_CHAT("messages"),
        OPENAI_RESPONSES("input"),
        CLAUDE("messages"),
        GEMINI("contents"),
    }

    private class Capture : Interceptor {
        var body: String? = null
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            body = request.body?.let { payload ->
                val sink = okio.Buffer()
                payload.writeTo(sink)
                sink.readUtf8()
            }
            throw IOException("captured without network")
        }
    }

    private fun model(protocol: Protocol) = Model(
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
        tools: List<Tool> = emptyList(),
    ): String {
        val capture = Capture()
        val client = OkHttpClient.Builder().addInterceptor(capture).build()
        val params = TextGenerationParams(
            model = model(protocol),
            temperature = 0.3f,
            tools = tools,
            sessionId = Uuid.random().toString(),
            privateRequest = true,
        )
        runCatching {
            runBlocking {
                withTimeoutOrNull(3_000) {
                    when (protocol) {
                        Protocol.OPENAI_CHAT -> OpenAIProvider(client).streamText(
                            ProviderSetting.OpenAI(apiKey = "test-key", baseUrl = "https://example.invalid/v1"),
                            messages, params,
                        ).collect { }

                        Protocol.OPENAI_RESPONSES -> OpenAIProvider(client).streamText(
                            ProviderSetting.OpenAI(
                                apiKey = "test-key",
                                baseUrl = "https://example.invalid/v1",
                                useResponseApi = true,
                            ),
                            messages, params,
                        ).collect { }

                        Protocol.CLAUDE -> ClaudeProvider(client).streamText(
                            ProviderSetting.Claude(
                                apiKey = "test-key",
                                baseUrl = "https://example.invalid/v1",
                                promptCaching = true,
                            ),
                            messages, params,
                        ).collect { }

                        Protocol.GEMINI -> GoogleProvider(client).streamText(
                            ProviderSetting.Google(apiKey = "test-key"),
                            messages, params,
                        ).collect { }
                    }
                }
            }
        }
        return checkNotNull(capture.body) { "请求没有到达 OkHttp 拦截器：$protocol" }
    }

    private val assistant = Assistant(name = "A", enableMemory = true, memoryRecallTokenBudget = 2_000)
    private val scope = assistant.id.toString()

    private val profile = """
        ---
        name: profile
        ---

        - [stated] 我在杭州做 Android 开发，长期目标是完成 Rikkahub-M 的 2.x 系列
    """.trimIndent()

    private val preferences = """
        ---
        name: preferences
        ---

        - [stated] 回答尽量短，先给结论，不要客套
    """.trimIndent()

    private val ongoing = """
        ---
        name: rikkahub
        title: Rikkahub-M
        ---

        - [stated] 2.2.4 在做跨会话人格连续性
    """.trimIndent()

    private fun repository() = MemoryRepository(FakeMemoryDAO())

    private fun seed(repo: MemoryRepository) = runBlocking {
        repo.writeFile(scope, "/profile.md", profile, MemoryRepository.NEW_FILE_VERSION)
        repo.writeFile(scope, "/preferences.md", preferences, MemoryRepository.NEW_FILE_VERSION)
        repo.writeFile(scope, "/areas/rikkahub.md", ongoing, MemoryRepository.NEW_FILE_VERSION)
    }

    private fun store(repo: MemoryRepository) = object : MemoryRecallStore {
        override suspend fun search(scope: String, query: String): RecallResult =
            RecallResult(emptyList(), 0, 0, query, broad = false, filterReasons = emptyMap())

        override suspend fun file(scope: String, path: String) = repo.getFile(scope, path)

        override suspend fun list(scope: String, prefix: String, limit: Int) =
            repo.listForChat(scope, prefix, limit)
    }

    private fun recentThread() = RecentThread(
        assistantId = assistant.id,
        conversationId = Uuid.random(),
        title = "Rikkahub-M 2.2.4 记忆连续性",
        updatedAt = System.currentTimeMillis(),
        workspaceId = null,
        consolidated = false,
        messages = listOf(
            RecentThreadMessage("user", "先做核心关系层，再补近期会话桥接"),
            RecentThreadMessage("assistant", "好，核心层每轮注入偏好和进行中的项目"),
        ),
    )

    @Test
    fun `all four protocols put continuity after the current question and never rewrite the system prompt`() {
        val repo = repository()
        seed(repo)
        val question = UIMessage.user("继续吧")
        val history = listOf(
            UIMessage.user("上一轮：把记忆改成四层"),
            UIMessage.assistant("先做核心关系层"),
        )
        val conversation = history + question
        val system = buildSystemPrompt(
            assistant = assistant,
            conversationSystemPrompt = null,
            tools = emptyList(),
            model = model(Protocol.OPENAI_CHAT),
            messages = conversation,
        )
        // 先造好会话再取 now：真实库里 updateAt 不会晚于读取时刻
        val thread = recentThread()
        val continuity = runBlocking {
            checkNotNull(
                buildContinuityInjection(
                    assistant = assistant,
                    query = "继续吧",
                    hasTools = false,
                    store = store(repo),
                    conversationId = Uuid.random(),
                    recentSource = object : RecentThreadSource {
                        override suspend fun recentThreads(
                            assistantId: Uuid,
                            excludeConversationId: Uuid,
                            since: Long,
                            limit: Int,
                        ) = listOf(thread)
                    },
                )
            )
        }
        assertTrue("近期层没有生成，后续断言无意义", continuity.recent != null)
        assertTrue(
            "近期层正文里没有标题：${continuity.recent?.prompt}",
            continuity.recent?.prompt?.contains("记忆连续性") == true,
        )
        val base = buildBaseMessages(system, conversation, assistant.contextMessageLimit)
        val messages = base.withContinuityInjection(continuity, question.id)

        assertEquals("连续性只增加一条合成消息", base.size + 1, messages.size)
        Protocol.values().forEach { protocol ->
            val body = capture(protocol, messages)
            val questionAt = body.indexOf("继续吧")
            val coreAt = body.indexOf("回答尽量短")
            val recentAt = body.indexOf("Rikkahub-M 2.2.4 记忆连续性")
            assertTrue("$protocol 缺少当前问题", questionAt >= 0)
            assertTrue("$protocol 缺少核心关系记忆", coreAt > questionAt)
            assertTrue("$protocol 缺少近期衔接（question=$questionAt core=$coreAt recent=$recentAt）：${body.take(3000)}", recentAt > questionAt)
        }
    }

    @Test
    fun `the system prompt bytes do not change when continuity layers change between turns`() {
        val repo = repository()
        seed(repo)
        val system = buildSystemPrompt(
            assistant = assistant,
            conversationSystemPrompt = null,
            tools = emptyList(),
            model = model(Protocol.CLAUDE),
            messages = emptyList(),
        )
        val first = listOf(UIMessage.system(system), UIMessage.user("你好"))
        val second = listOf(UIMessage.system(system), UIMessage.user("你好"), UIMessage.assistant("你好"))
        val firstBody = capture(Protocol.CLAUDE, first.withContinuityInjection(
            runBlocking {
                buildContinuityInjection(assistant, "你好", false, store(repo), Uuid.random(), recentSource = null)
            },
            first.last().id,
        ))
        val secondBody = capture(Protocol.CLAUDE, second.withContinuityInjection(
            runBlocking {
                buildContinuityInjection(assistant, "继续吧", false, store(repo), Uuid.random(), recentSource = null)
            },
            second.last().id,
        ))
        val firstSystemEnd = firstBody.indexOf("你好")
        val secondSystemEnd = secondBody.indexOf("你好")
        assertTrue(firstSystemEnd > 0 && secondSystemEnd > 0)
        assertEquals(
            "系统提示词必须逐字一致",
            firstBody.take(firstSystemEnd),
            secondBody.take(secondSystemEnd),
        )
    }
}
