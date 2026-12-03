package me.rerere.ai.provider

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.mock.MockProviderGateway
import me.rerere.ai.provider.mock.ScriptedResponse
import me.rerere.ai.provider.mock.collectChunks
import me.rerere.ai.provider.providers.claude.ClaudeProvider
import me.rerere.ai.provider.providers.google.GoogleProvider
import me.rerere.ai.provider.providers.openai.OpenAIProvider
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.util.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-031 协议矩阵（一）：**请求体字段映射**。
 *
 * 四个协议（OpenAI Chat Completions / OpenAI Responses / Claude Messages / Gemini），
 * 每条用例只从一个真实的 Provider 入口（`streamText`）出发，经过真实 OkHttp、真实序列化，
 * 断言最终发给模拟服务的 JSON。这样断言的是线上的那份请求体，而不是内部函数的返回值。
 *
 * 与 `FinalHttpRequestSerializationTest` 的分工：那边用拦截器抛异常截获请求（只覆盖
 * 「请求长什么样」），这里返回 200 让请求走到收尾，因此同一条用例既看请求体也看后续行为，
 * 不会因为拦截器异常掩盖 Provider 在发送后才暴露的问题。
 */
class ProviderProtocolMatrixTest {

    private val gateway = MockProviderGateway()

    private val imageDataUri = "data:image/png;base64,AAAA"

    private fun model(
        id: String = "gpt-4o-mini",
        abilities: List<ModelAbility> = listOf(ModelAbility.TOOL, ModelAbility.REASONING),
        inputModalities: List<Modality> = listOf(Modality.TEXT, Modality.IMAGE),
    ) = Model(
        modelId = id,
        displayName = id,
        abilities = abilities,
        inputModalities = inputModalities,
    )

    private fun sampleTool() = Tool(
        name = "search_conversations",
        description = "搜索历史会话",
        parameters = {
            InputSchema.Obj(
                properties = JsonObject(
                    mapOf("query" to JsonObject(mapOf("type" to kotlinx.serialization.json.JsonPrimitive("string")))),
                ),
                required = listOf("query"),
            )
        },
        execute = { emptyList() },
    )

    private fun systemAndUser(): List<UIMessage> = listOf(
        UIMessage(role = MessageRole.SYSTEM, parts = listOf(UIMessagePart.Text("你是助手"))),
        UIMessage(
            role = MessageRole.USER,
            parts = listOf(UIMessagePart.Text("看图"), UIMessagePart.Image(imageDataUri)),
        ),
    )

    private fun params(
        model: Model = model(),
        reasoningLevel: ReasoningLevel = ReasoningLevel.HIGH,
    ) = TextGenerationParams(
        model = model,
        temperature = 0.2f,
        maxTokens = 256,
        tools = listOf(sampleTool()),
        reasoningLevel = reasoningLevel,
        sessionId = "fixed-session",
        privateRequest = true,
    )

    private fun sentBody(): JsonObject = json.parseToJsonElement(gateway.lastBody()).jsonObject

    @Test
    fun `chat completions maps system multimodal tools and reasoning`() = runBlocking {
        gateway.respond(ScriptedResponse.sse("data: [DONE]\n\n"))
        OpenAIProvider(gateway.client)
            .streamText(
                ProviderSetting.OpenAI(apiKey = "fixture", baseUrl = "https://api.openai.com/v1"),
                systemAndUser(),
                params(),
            )
            .collectChunks()

        val body = sentBody()
        assertEquals("gpt-4o-mini", body["model"]!!.jsonPrimitive.content)
        assertEquals("true", body["stream"]!!.jsonPrimitive.content)
        assertEquals("256", body["max_tokens"]!!.jsonPrimitive.content)

        val messages = body["messages"]!!.jsonArray.map { it.jsonObject }
        // 系统提示必须是 messages 里的第一条（Chat Completions 没有顶层 system 字段）
        assertEquals("system", messages[0]["role"]!!.jsonPrimitive.content)
        assertEquals("你是助手", messages[0]["content"]!!.jsonPrimitive.content)

        // 多模态：文本与图片各自成一个 content part，图片仍用 data URI（OpenAI 要带前缀）
        val parts = messages[1]["content"]!!.jsonArray.map { it.jsonObject }
        assertEquals("text", parts[0]["type"]!!.jsonPrimitive.content)
        assertEquals("image_url", parts[1]["type"]!!.jsonPrimitive.content)
        assertEquals(
            imageDataUri,
            parts[1]["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content,
        )

        val function = body["tools"]!!.jsonArray.first().jsonObject["function"]!!.jsonObject
        assertEquals("search_conversations", function["name"]!!.jsonPrimitive.content)
        assertEquals("high", body["reasoning_effort"]!!.jsonPrimitive.content)
    }

    @Test
    fun `chat completions drops sampling parameters for models that reject them`() = runBlocking {
        gateway.respond(ScriptedResponse.sse("data: [DONE]\n\n"))
        // GPT-5 系不接受 temperature，带上会被 400
        OpenAIProvider(gateway.client)
            .streamText(
                ProviderSetting.OpenAI(apiKey = "fixture", baseUrl = "https://api.openai.com/v1"),
                systemAndUser(),
                params(model = model(id = "gpt-5")),
            )
            .collectChunks()

        val body = sentBody()
        assertTrue("GPT-5 不应带 temperature", !body.containsKey("temperature"))
        // 但 max_tokens 仍然要发，否则回复长度不受控
        assertEquals("256", body["max_tokens"]!!.jsonPrimitive.content)
    }

    @Test
    fun `responses api moves system into instructions and uses input`() = runBlocking {
        gateway.respond(ScriptedResponse.sse("data: [DONE]\n\n"))
        OpenAIProvider(gateway.client)
            .streamText(
                ProviderSetting.OpenAI(
                    apiKey = "fixture",
                    baseUrl = "https://api.openai.com/v1",
                    useResponseApi = true,
                ),
                systemAndUser(),
                params(model = model(id = "gpt-5")),
            )
            .collectChunks()

        val body = sentBody()
        // Responses 协议没有 messages；系统提示走 instructions，且不能出现在 input 里
        assertTrue("Responses 不应带 messages", !body.containsKey("messages"))
        assertEquals("你是助手", body["instructions"]!!.jsonPrimitive.content)
        assertEquals("false", body["store"]!!.jsonPrimitive.content)

        val input = body["input"]!!.jsonArray.map { it.jsonObject }
        assertTrue(
            "input 里不应再出现 system/developer 角色",
            input.none { it["role"]?.jsonPrimitive?.content == "system" },
        )
        assertEquals("user", input.first()["role"]!!.jsonPrimitive.content)

        val tool = body["tools"]!!.jsonArray.first().jsonObject
        assertEquals("function", tool["type"]!!.jsonPrimitive.content)
        assertEquals("search_conversations", tool["name"]!!.jsonPrimitive.content)
        assertEquals("false", tool["strict"]!!.jsonPrimitive.content)
        assertEquals(
            "high",
            body["reasoning"]!!.jsonObject["effort"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun `claude keeps system at top level and sends bare base64 image data`() = runBlocking {
        gateway.respond(ScriptedResponse.sse("event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n"))
        ClaudeProvider(gateway.client)
            .streamText(
                ProviderSetting.Claude(apiKey = "fixture", baseUrl = "https://api.anthropic.com/v1"),
                systemAndUser(),
                params(model = model(id = "claude-sonnet-4")),
            )
            .collectChunks()

        val body = sentBody()
        // Anthropic 的 system 是顶层数组，混进 messages 会被拒绝
        val systemBlocks = body["system"]!!.jsonArray.map { it.jsonObject }
        assertEquals("text", systemBlocks.first()["type"]!!.jsonPrimitive.content)
        assertEquals("你是助手", systemBlocks.first()["text"]!!.jsonPrimitive.content)

        val messages = body["messages"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("user"), messages.map { it["role"]!!.jsonPrimitive.content })
        val content = messages.first()["content"]!!.jsonArray.map { it.jsonObject }
        assertEquals("text", content[0]["type"]!!.jsonPrimitive.content)

        // 关键映射：Anthropic 的 source.data 要**裸 base64**，不能带 data: 前缀
        val image = content[1]
        assertEquals("image", image["type"]!!.jsonPrimitive.content)
        val source = image["source"]!!.jsonObject
        assertEquals("base64", source["type"]!!.jsonPrimitive.content)
        assertEquals("image/png", source["media_type"]!!.jsonPrimitive.content)
        assertEquals("AAAA", source["data"]!!.jsonPrimitive.content)

        val tool = body["tools"]!!.jsonArray.first().jsonObject
        assertEquals("search_conversations", tool["name"]!!.jsonPrimitive.content)
        assertEquals("object", tool["input_schema"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(
            "adaptive",
            body["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun `google sends systemInstruction contents and functionDeclarations`() = runBlocking {
        gateway.respond(
            ScriptedResponse.sse(
                "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"ok\"}]},\"finishReason\":\"STOP\"}]}\n\n",
            ),
        )
        GoogleProvider(gateway.client)
            .streamText(
                ProviderSetting.Google(apiKey = "fixture", baseUrl = "https://generativelanguage.googleapis.com/v1beta"),
                systemAndUser(),
                params(model = model(id = "gemini-2.5-flash")),
            )
            .collectChunks()

        assertTrue(
            "应当走 streamGenerateContent：${gateway.lastExchange().url}",
            gateway.lastExchange().url.contains(":streamGenerateContent"),
        )
        assertTrue(
            "流式要带 alt=sse：${gateway.lastExchange().url}",
            gateway.lastExchange().url.contains("alt=sse"),
        )

        val body = sentBody()
        val systemParts = body["systemInstruction"]!!.jsonObject["parts"]!!.jsonArray.map { it.jsonObject }
        assertEquals("你是助手", systemParts.first()["text"]!!.jsonPrimitive.content)

        val contents = body["contents"]!!.jsonArray.map { it.jsonObject }
        // system 不进 contents；用户消息按 Gemini 的 parts 结构展开
        assertEquals(listOf("user"), contents.map { it["role"]!!.jsonPrimitive.content })
        val parts = contents.first()["parts"]!!.jsonArray.map { it.jsonObject }
        assertEquals("看图", parts[0]["text"]!!.jsonPrimitive.content)
        val inline = parts[1]["inlineData"]!!.jsonObject
        assertEquals("image/png", inline["mimeType"]!!.jsonPrimitive.content)
        // 关键映射：inlineData.data 要**裸 base64**，不能带 data: 前缀
        assertEquals("AAAA", inline["data"]!!.jsonPrimitive.content)

        val declaration = body["tools"]!!.jsonArray.first().jsonObject["functionDeclarations"]!!
            .jsonArray.first().jsonObject
        assertEquals("search_conversations", declaration["name"]!!.jsonPrimitive.content)
        assertTrue(
            "推理模型要带 thinkingConfig",
            body["generationConfig"]!!.jsonObject.containsKey("thinkingConfig"),
        )
    }

    @Test
    fun `every protocol sends the same conversation as the same bytes twice`() = runBlocking {
        val protocols: List<Pair<String, suspend () -> Unit>> = listOf(
            "chat-completions" to {
                gateway.respond(ScriptedResponse.sse("data: [DONE]\n\n"))
                OpenAIProvider(gateway.client).streamText(
                    ProviderSetting.OpenAI(apiKey = "fixture", baseUrl = "https://api.openai.com/v1"),
                    systemAndUser(),
                    params(),
                ).collectChunks()
            },
            "responses" to {
                gateway.respond(ScriptedResponse.sse("data: [DONE]\n\n"))
                OpenAIProvider(gateway.client).streamText(
                    ProviderSetting.OpenAI(
                        apiKey = "fixture",
                        baseUrl = "https://api.openai.com/v1",
                        useResponseApi = true,
                    ),
                    systemAndUser(),
                    params(),
                ).collectChunks()
            },
            "claude" to {
                gateway.respond(ScriptedResponse.sse("event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n"))
                ClaudeProvider(gateway.client).streamText(
                    ProviderSetting.Claude(apiKey = "fixture", baseUrl = "https://api.anthropic.com/v1"),
                    systemAndUser(),
                    params(model = model(id = "claude-sonnet-4")),
                ).collectChunks()
            },
            "google" to {
                gateway.respond(
                    ScriptedResponse.sse(
                        "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"ok\"}]},\"finishReason\":\"STOP\"}]}\n\n",
                    ),
                )
                GoogleProvider(gateway.client).streamText(
                    ProviderSetting.Google(
                        apiKey = "fixture",
                        baseUrl = "https://generativelanguage.googleapis.com/v1beta",
                    ),
                    systemAndUser(),
                    params(model = model(id = "gemini-2.5-flash")),
                ).collectChunks()
            },
        )

        protocols.forEach { (name, send) ->
            send()
            val first = gateway.lastBody()
            send()
            val second = gateway.lastBody()
            // 同一份输入必须逐字节一致，否则上游前缀缓存与回归对比都失去意义
            assertEquals("$name 请求体不稳定", first, second)
        }
    }
}
