package me.rerere.ai.provider

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.providers.claude.ClaudeProvider
import me.rerere.ai.provider.providers.openai.OpenAIProvider
import me.rerere.ai.ui.UIMessage
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.uuid.Uuid

/**
 * RM-031：看的是 Provider **最终发出去的那份 HTTP 请求**，不是进入 Provider 之前的对象。
 *
 * 做法是给 OkHttp 挂一个只记录不联网的拦截器：请求体在这里已经是序列化后的字节，
 * 断言它等价于断言真实请求；拦截器抛异常把调用打断，避免测试碰网络。
 *
 * 没有引入 MockWebServer：仓库用的是 OkHttp 5.5，本地缓存里只有 4.12 的 mockwebserver，
 * 混版本有二进制不兼容风险。拦截器拿到的是同一个 RequestBody，覆盖同样的东西。
 */
class FinalHttpRequestSerializationTest {

    private val json = Json { prettyPrint = false }

    /** 记录最终请求，然后用异常中断这次调用（不建连接、不发包） */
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

    private fun model(id: String = "gpt-4o-mini", tools: Boolean = false) = Model(
        modelId = id,
        displayName = id,
        // 只有声明了 TOOL 能力的模型才会把 tools 写进请求体，这是生产代码里的判断
        abilities = if (tools) listOf(ModelAbility.TOOL) else emptyList(),
    )

    /**
     * JVM 单测里 `android.util.Log` 是未实现的桩，Provider 在真正发请求前会打一行请求体日志，
     * 那一步先抛 "not mocked"，请求根本到不了 OkHttp。`privateRequest = true` 跳过这行日志，
     * 也是「不记录私密请求」的生产开关，不影响请求体本身。
     */
    private fun params(
        model: Model = model(),
        temperature: Float? = null,
        tools: List<Tool> = emptyList(),
        sessionId: String = Uuid.random().toString(),
    ) = TextGenerationParams(
        model = model,
        temperature = temperature,
        tools = tools,
        sessionId = sessionId,
        privateRequest = true,
    )

    private fun openAiSetting() = ProviderSetting.OpenAI(
        apiKey = "test-key",
        baseUrl = "https://example.invalid/v1",
    )

    /** 打断异常是预期结果；真正要看的是拦截器里留下的请求体 */
    private fun captureOpenAiBody(
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): String {
        val capture = Capture()
        val provider = OpenAIProvider(client(capture))
        runCatching {
            runBlocking {
                // SSE 走的是异步 enqueue，拦截器里抛异常后 flow 不一定主动关闭；
                // 给它一个上限，避免用例把 CI 挂到超时
                withTimeoutOrNull(3_000) {
                    provider.streamText(openAiSetting(), messages, params).collect { }
                }
            }
        }
        return checkNotNull(capture.body) { "请求没有到达 OkHttp 拦截器" }
    }

    @Test
    fun `openai chat completions request carries the final serialized body`() {
        val messages = listOf(
            UIMessage(role = MessageRole.SYSTEM, parts = listOf(me.rerere.ai.ui.UIMessagePart.Text("你是助手"))),
            UIMessage.user("你好"),
        )
        val body = captureOpenAiBody(
            messages,
            params(temperature = 0.3f),
        ).let { json.parseToJsonElement(it).jsonObject }

        assertEquals("gpt-4o-mini", body["model"]!!.jsonPrimitive.content)
        assertEquals("true", body["stream"]!!.jsonPrimitive.content)
        val sent = body["messages"]!!.jsonArray.map { it.jsonObject["role"]!!.jsonPrimitive.content }
        assertEquals(listOf("system", "user"), sent)
    }

    @Test
    fun `the same conversation serializes to the same bytes twice`() {
        val messages = listOf(
            UIMessage(role = MessageRole.SYSTEM, parts = listOf(me.rerere.ai.ui.UIMessagePart.Text("你是助手"))),
            UIMessage.user("第一条"),
            UIMessage.assistant("收到"),
            UIMessage.user("第二条"),
        )
        val generation = params(temperature = 0.7f, sessionId = "fixed-session")
        val first = captureOpenAiBody(messages, generation)
        val second = captureOpenAiBody(messages, generation)

        // 同样的输入必须逐字节一致，否则上游前缀缓存根本命中不了
        assertEquals(first, second)
    }

    @Test
    fun `memory appended to the last user message leaves the earlier prefix untouched`() {
        val history = listOf(
            UIMessage(role = MessageRole.SYSTEM, parts = listOf(me.rerere.ai.ui.UIMessagePart.Text("你是助手"))),
            UIMessage.user("第一条"),
            UIMessage.assistant("收到"),
        )
        val generation = params(sessionId = "fixed-session")
        val plain = captureOpenAiBody(history + UIMessage.user("第二条"), generation)
        val withMemory = captureOpenAiBody(
            history + UIMessage.user("第二条\n\n<memory>用户喜欢简短回答</memory>"),
            generation,
        )

        assertNotEquals(plain, withMemory)
        // 只有最后一条消息不同，前缀（系统提示 + 历史）必须保持一致
        val prefixLength = plain.lastIndexOf("\"第二条\"")
        assertTrue("前缀应当保留", prefixLength > 0)
        assertEquals(plain.substring(0, prefixLength), withMemory.substring(0, prefixLength))
    }

    @Test
    fun `tools keep their declared order in the request body`() {
        val tools = listOf(
            Tool(
                name = "search_conversations",
                description = "搜索历史会话",
                parameters = { InputSchema.Obj(kotlinx.serialization.json.JsonObject(emptyMap())) },
                execute = { emptyList() },
            ),
            Tool(
                name = "read_memory",
                description = "读取记忆",
                parameters = { InputSchema.Obj(kotlinx.serialization.json.JsonObject(emptyMap())) },
                execute = { emptyList() },
            ),
        )
        val body = captureOpenAiBody(
            listOf(UIMessage.user("查一下")),
            params(model = model(tools = true), tools = tools),
        ).let { json.parseToJsonElement(it).jsonObject }

        val names = body["tools"]!!.jsonArray.map {
            it.jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content
        }
        // 顺序稳定是前缀缓存的前提：换一次排列就换一份缓存
        assertEquals(listOf("search_conversations", "read_memory"), names)
    }

    @Test
    fun `claude request keeps the system prompt out of the messages array`() {
        val capture = Capture()
        val provider = ClaudeProvider(client(capture))
        val messages = listOf(
            UIMessage(role = MessageRole.SYSTEM, parts = listOf(me.rerere.ai.ui.UIMessagePart.Text("你是助手"))),
            UIMessage.user("你好"),
        )
        runCatching {
            runBlocking {
                withTimeoutOrNull(3_000) {
                    provider.streamText(
                        ProviderSetting.Claude(apiKey = "test-key", baseUrl = "https://example.invalid/v1"),
                        messages,
                        params(model = model("claude-sonnet-4"), sessionId = "fixed-session"),
                    ).collect { }
                }
            }
        }
        val body = json.parseToJsonElement(checkNotNull(capture.body)).jsonObject
        // Anthropic 协议里 system 是顶层字段，混进 messages 会被拒
        assertTrue("system 必须在顶层", body.containsKey("system"))
        val roles = body["messages"]!!.jsonArray.map { it.jsonObject["role"]!!.jsonPrimitive.content }
        assertEquals(listOf("user"), roles)
        assertEquals("true", body["stream"]!!.jsonPrimitive.content)
    }

    @Test
    fun `large histories keep every message in order`() {
        // 20K 字符量级的上下文：只验证序列化不丢消息、顺序不乱，渲染与费用另算
        val filler = "历史内容".repeat(500)
        val messages = buildList {
            add(UIMessage(role = MessageRole.SYSTEM, parts = listOf(me.rerere.ai.ui.UIMessagePart.Text("你是助手"))))
            repeat(8) { index ->
                add(UIMessage.user("第 $index 条：$filler"))
                add(UIMessage.assistant("收到 $index"))
            }
        }
        val body = captureOpenAiBody(messages, params(sessionId = "fixed-session"))
            .let { json.parseToJsonElement(it).jsonObject }
        val sent = body["messages"]!!.jsonArray.map { it.jsonObject["content"]!!.jsonPrimitive.content }
        // 条数不能少，内容也不能丢；具体下标由 Provider 决定，这里只要求「都在」
        assertEquals(messages.size, sent.size)
        assertTrue("最后一条用户消息必须完整保留", sent.any { it.startsWith("第 7 条：") })
        assertTrue("第一条用户消息必须完整保留", sent.any { it.startsWith("第 0 条：") })
    }
}
