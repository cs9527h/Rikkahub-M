package me.rerere.rikkahub.data.ai.cache

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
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
import me.rerere.rikkahub.data.ai.buildBaseMessages
import me.rerere.rikkahub.data.ai.buildSystemPrompt
import me.rerere.rikkahub.data.ai.memory.MemoryRecallStore
import me.rerere.rikkahub.data.ai.memory.RecallInjection
import me.rerere.rikkahub.data.ai.memory.buildRecallInjection
import me.rerere.rikkahub.data.ai.memory.withRecallInjection
import me.rerere.rikkahub.data.ai.tools.buildMemoryTools
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.File
import java.io.IOException
import kotlin.uuid.Uuid

/**
 * 「请求前缀稳定性」离线测试台。
 *
 * 走的是生产装配纯函数（[buildSystemPrompt] / [buildBaseMessages] / [withRecallInjection]），
 * 再把拼好的消息交给真实 Provider，在 OkHttp 拦截器里取**序列化后的请求体字节**，用
 * [RequestPrefixDiff] 做元素级 + 字节级前缀比对。不连网：拦截器读完 body 直接抛
 * [IOException]，Provider 侧的网络/真实缓存命中属于外部阻塞项，不在本测试台内宣称。
 *
 * 报告只记录下标、角色、长度、哈希与复用比例，不回显正文、工具参数或密钥。
 */
internal class PrefixStabilityHarness(
    private val assistant: Assistant = Assistant(
        name = "CacheHarness",
        enableMemory = true,
        memoryRecallTokenBudget = 2_000,
    ),
) {
    enum class Protocol(val messageKey: String, val label: String) {
        OPENAI_CHAT("messages", "openai-chat"),
        CLAUDE("messages", "anthropic-claude"),
        GEMINI("contents", "google-gemini"),
    }

    val repo: MemoryRepository = MemoryRepository(FakeMemoryDAO())
    val scope: String = assistant.id.toString()
    val tools: List<Tool> = buildMemoryTools(repo, scope)

    private val store = object : MemoryRecallStore {
        override suspend fun search(scope: String, query: String) =
            repo.searchRecallWithDiagnostics(scope, query)

        override suspend fun file(scope: String, path: String) = repo.getFile(scope, path)
    }

    private val rows = mutableListOf<JsonObject>()

    fun model(protocol: Protocol): Model = Model(
        modelId = when (protocol) {
            Protocol.OPENAI_CHAT -> "gpt-4o-mini"
            Protocol.CLAUDE -> "claude-sonnet-4"
            Protocol.GEMINI -> "gemini-2.5-flash"
        },
        displayName = "prefix-cache-test",
        abilities = listOf(ModelAbility.TOOL),
    )

    /** 复刻生产 `buildStep` 的召回一步：问题为空或记忆关闭时返回 null。 */
    suspend fun recallFor(question: String): RecallInjection? =
        buildRecallInjection(assistant, question, tools.isNotEmpty(), store)

    /**
     * 生产装配路径：系统提示词 → 截断后的历史 → 本轮召回合成尾巴。
     * [history] 不含本轮问题；[question] 是本轮用户消息。
     */
    fun assemble(
        protocol: Protocol,
        history: List<UIMessage>,
        question: UIMessage,
        injection: RecallInjection?,
    ): List<UIMessage> {
        val conversation = history + question
        val system = buildSystemPrompt(
            assistant = assistant,
            conversationSystemPrompt = null,
            tools = tools,
            model = model(protocol),
            messages = conversation,
        )
        val base = buildBaseMessages(
            systemPrompt = system,
            messages = conversation,
            contextMessageLimit = assistant.contextMessageLimit,
        )
        return base.withRecallInjection(injection, question.id)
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

    /** 真实 Provider 序列化路径，返回拦截器抓到的请求体文本。 */
    fun capture(protocol: Protocol, messages: List<UIMessage>): String {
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
                            ProviderSetting.OpenAI(
                                apiKey = "test-key",
                                baseUrl = "https://example.invalid/v1",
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

    /** 两次请求体逐字段前缀比对，并把结果记进矩阵报告。 */
    fun compare(
        scenario: String,
        protocol: Protocol,
        previous: String,
        current: String,
        note: String = "",
    ): RequestPrefixDiff.PrefixReport {
        val report = RequestPrefixDiff.compare(previous, current, protocol.messageKey)
        rows += buildJsonObject {
            put("scenario", scenario)
            put("protocol", protocol.label)
            put("messageKey", protocol.messageKey)
            put("previousElements", report.previousElements)
            put("currentElements", report.currentElements)
            put("firstDivergentElement", report.firstDivergentElement)
            put("previousDivergentRole", report.previousDivergentRole)
            put("currentDivergentRole", report.currentDivergentRole)
            put("reusedMessageChars", report.reusedMessageChars)
            put("previousMessageChars", report.previousMessageChars)
            put("reusedMessageRatio", report.reusedMessageRatio)
            put("divergenceInsidePrefix", report.divergenceInsidePrefix)
            put("commonPrefixHash", report.commonPrefixHash)
            put("note", note)
        }
        println("RM-CACHE [$scenario][${protocol.label}] ${report.describe()}")
        return report
    }

    fun assistantForTest(): Assistant = assistant

    fun seedMemory(path: String, content: String) = runBlocking {
        repo.writeFile(scope, path, content, MemoryRepository.NEW_FILE_VERSION)
    }

    /** 追加一行记忆内容（模拟后台整理写入），用于整理前后 / 更新场景。 */
    fun appendMemory(path: String, line: String) = runBlocking {
        val current = repo.getFile(scope, path) ?: return@runBlocking
        repo.appendToFile(scope, path, line, current.version)
    }

    fun deleteMemory(path: String) = runBlocking {
        repo.deleteFile(scope, path)
    }

    fun memoryContent(path: String): String? = runBlocking {
        repo.getFile(scope, path)?.content
    }

    /** 落盘矩阵报告（只含结构与哈希，不含正文）。 */
    fun writeReport(dir: String = "build/prompt-cache") {
        val directory = File(dir).apply { mkdirs() }
        val json = Json { prettyPrint = true }
        val element: JsonElement = JsonArray(rows)
        File(directory, "prefix-matrix.json").writeText(json.encodeToString(JsonElement.serializer(), element))
    }

    companion object {
        /** 用稳定时间戳造一条用户消息，避免默认 `Clock.System.now()` 让历史本身随轮次漂移。 */
        fun user(text: String, at: kotlinx.datetime.LocalDateTime): UIMessage =
            UIMessage.user(text).copy(createdAt = at)

        fun assistant(text: String, at: kotlinx.datetime.LocalDateTime): UIMessage =
            UIMessage.assistant(text).copy(createdAt = at)
    }
}
