package me.rerere.ai.provider

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-031 / RM-030 / RM-022 / RM-026 的最终 HTTP 请求级回归。
 *
 * 与既有 `ProviderProtocolMatrixTest`（请求形状 + 工具顺序的首轮覆盖）、
 * `FinalHttpRequestSerializationTest`（OpenAI Chat 前缀字节稳定性）互补：
 * 本类把断言统一压到「Provider 真正发出的那份 OkHttp Request」上，补齐：
 *
 * 1. 四条协议（Chat Completions / Responses / Claude Messages / Gemini）最终请求体里
 *    model、stream 标志、消息角色顺序、工具声明顺序、图片编码与鉴权头；
 * 2. Claude `cache_control` 在**序列化后的请求体**上的落点（既有
 *    `ClaudePromptCacheRequestTest` 走反射调内部 buildMessageRequest，这里走真实发送路径）；
 * 3. 记忆召回只追加到最新一条用户消息：其余三条协议（Responses / Claude / Gemini）
 *    的系统提示与历史前缀字节不变，锁定 RM-033「核查最终实际 HTTP 请求序列化内容」的契约。
 *
 * 网络由 [MockProviderGateway] 的应用层拦截器接管：不建连接、不联网，但拿到的是
 * OkHttp 真正序列化后的 Request，SSE 读取器与失败分类也走生产代码。
 * 所有 usage / 费用口径的真实供应商核对仍需 API Key，属于外部阻塞，见
 * `docs/audit/2026-12-04-c-group-http-evidence-and-blockers.md`。
 */
class FinalHttpRequestFieldRegressionTest {

    private val json = Json { prettyPrint = false }
    private val gateway = MockProviderGateway()

    private val imageDataUri = "data:image/png;base64,AAAA"

    private fun model(
        id: String,
        abilities: List<ModelAbility> = listOf(ModelAbility.TOOL, ModelAbility.REASONING),
        inputModalities: List<Modality> = listOf(Modality.TEXT, Modality.IMAGE),
    ) = Model(
        modelId = id,
        displayName = id,
        abilities = abilities,
        inputModalities = inputModalities,
    )

    private fun tool(name: String) = Tool(
        name = name,
        description = "工具 $name",
        parameters = {
            InputSchema.Obj(
                properties = JsonObject(
                    mapOf(
                        "query" to JsonObject(
                            mapOf("type" to JsonPrimitive("string")),
                        ),
                    ),
                ),
                required = listOf("query"),
            )
        },
        execute = { emptyList() },
    )

    private fun twoTools() = listOf(tool("alpha_tool"), tool("beta_tool"))

    private fun params(id: String, tools: List<Tool> = twoTools()) = TextGenerationParams(
        model = model(id),
        temperature = 0.2f,
        maxTokens = 256,
        tools = tools,
        reasoningLevel = ReasoningLevel.HIGH,
        sessionId = "fixed-session",
        privateRequest = true,
    )

    private fun systemAndUserWithImage() = listOf(
        UIMessage(role = MessageRole.SYSTEM, parts = listOf(UIMessagePart.Text("你是助手"))),
        UIMessage(
            role = MessageRole.USER,
            parts = listOf(UIMessagePart.Text("看图"), UIMessagePart.Image(imageDataUri)),
        ),
    )

    private fun sentBody(): JsonObject = json.parseToJsonElement(gateway.lastBody()).jsonObject

    private fun header(name: String): String? {
        val lower = name.lowercase()
        return gateway.lastExchange().headers.entries
            .firstOrNull { it.key.lowercase() == lower }
            ?.value?.firstOrNull()
    }

    // ---- 1. Chat Completions：字段、顺序、图片编码、鉴权头 ----

    @Test
    fun `chat completions final body keeps model stream role order tool order and bearer auth`() = runBlocking {
        gateway.respond(ScriptedResponse.sse("data: [DONE]\n\n"))
        OpenAIProvider(gateway.client)
            .streamText(
                ProviderSetting.OpenAI(apiKey = "fixture", baseUrl = "https://api.openai.com/v1"),
                systemAndUserWithImage(),
                params("gpt-4o-mini"),
            )
            .collectChunks()

        val body = sentBody()
        assertEquals("gpt-4o-mini", body["model"]!!.jsonPrimitive.content)
        assertEquals("true", body["stream"]!!.jsonPrimitive.content)

        val messages = body["messages"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("system", "user"), messages.map { it["role"]!!.jsonPrimitive.content })

        val toolNames = body["tools"]!!.jsonArray.map {
            it.jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content
        }
        // 工具声明顺序必须与传入一致：重排会让上游前缀缓存失效，也会改变工具选择面
        assertEquals(listOf("alpha_tool", "beta_tool"), toolNames)

        val imagePart = messages[1]["content"]!!.jsonArray
            .map { it.jsonObject }.first { it["type"]?.jsonPrimitive?.content == "image_url" }
        assertEquals(imageDataUri, imagePart["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content)

        assertEquals("Bearer fixture", header("Authorization"))
    }

    // ---- 2. Responses：input / instructions / 工具顺序 / 图片 / 鉴权头 ----

    @Test
    fun `responses final body keeps model stream instructions input order tool order and bearer auth`() = runBlocking {
        gateway.respond(ScriptedResponse.sse("data: [DONE]\n\n"))
        OpenAIProvider(gateway.client)
            .streamText(
                ProviderSetting.OpenAI(
                    apiKey = "fixture",
                    baseUrl = "https://api.openai.com/v1",
                    useResponseApi = true,
                ),
                systemAndUserWithImage(),
                params("gpt-5"),
            )
            .collectChunks()

        val body = sentBody()
        assertEquals("gpt-5", body["model"]!!.jsonPrimitive.content)
        assertEquals("true", body["stream"]!!.jsonPrimitive.content)
        assertEquals("你是助手", body["instructions"]!!.jsonPrimitive.content)
        assertFalse("Responses 不应带 messages", body.containsKey("messages"))

        val input = body["input"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("user"), input.map { it["role"]!!.jsonPrimitive.content })

        val toolNames = body["tools"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }
        assertEquals(listOf("alpha_tool", "beta_tool"), toolNames)

        val image = input.flatMap { item ->
            (item["content"] as? kotlinx.serialization.json.JsonArray)?.map { it.jsonObject } ?: emptyList()
        }.first { it["type"]?.jsonPrimitive?.content == "input_image" }
        assertTrue(
            "Responses 图片必须是 data URI：${image["image_url"]}",
            image["image_url"]!!.jsonPrimitive.content.startsWith("data:image/png;base64,"),
        )

        assertEquals("Bearer fixture", header("Authorization"))
    }

    // ---- 3. Claude：顶层 system / 消息顺序 / 工具顺序 / 裸 base64 / 鉴权头 ----

    @Test
    fun `claude final body keeps model stream top level system order tool order and x api key`() = runBlocking {
        gateway.respond(ScriptedResponse.sse("event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n"))
        ClaudeProvider(gateway.client)
            .streamText(
                ProviderSetting.Claude(apiKey = "fixture", baseUrl = "https://api.anthropic.com/v1"),
                systemAndUserWithImage(),
                params("claude-sonnet-4"),
            )
            .collectChunks()

        val body = sentBody()
        assertEquals("claude-sonnet-4", body["model"]!!.jsonPrimitive.content)
        assertEquals("true", body["stream"]!!.jsonPrimitive.content)

        val systemBlocks = body["system"]!!.jsonArray.map { it.jsonObject }
        assertEquals("你是助手", systemBlocks.first()["text"]!!.jsonPrimitive.content)

        val messages = body["messages"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("user"), messages.map { it["role"]!!.jsonPrimitive.content })

        val toolNames = body["tools"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }
        assertEquals(listOf("alpha_tool", "beta_tool"), toolNames)

        val image = messages.first()["content"]!!.jsonArray
            .map { it.jsonObject }.first { it["type"]?.jsonPrimitive?.content == "image" }
        val source = image["source"]!!.jsonObject
        assertEquals("base64", source["type"]!!.jsonPrimitive.content)
        assertEquals("image/png", source["media_type"]!!.jsonPrimitive.content)
        assertEquals("AAAA", source["data"]!!.jsonPrimitive.content)

        assertEquals("fixture", header("x-api-key"))
    }

    // ---- 4. Gemini：URL 模型与 alt=sse / systemInstruction / contents 顺序 / 工具顺序 / 裸 base64 ----

    @Test
    fun `google final request keeps model in url systemInstruction contents order declaration order and key header`() = runBlocking {
        gateway.respond(
            ScriptedResponse.sse(
                "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"ok\"}]},\"finishReason\":\"STOP\"}]}\n\n",
            ),
        )
        GoogleProvider(gateway.client)
            .streamText(
                ProviderSetting.Google(
                    apiKey = "fixture",
                    baseUrl = "https://generativelanguage.googleapis.com/v1beta",
                ),
                systemAndUserWithImage(),
                params("gemini-2.5-flash"),
            )
            .collectChunks()

        val url = gateway.lastExchange().url
        assertTrue("URL 必须带模型 id：$url", url.contains("models/gemini-2.5-flash"))
        assertTrue("流式必须带 alt=sse：$url", url.contains("alt=sse"))

        val body = sentBody()
        val systemParts = body["systemInstruction"]!!.jsonObject["parts"]!!.jsonArray.map { it.jsonObject }
        assertEquals("你是助手", systemParts.first()["text"]!!.jsonPrimitive.content)

        val contents = body["contents"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("user"), contents.map { it["role"]!!.jsonPrimitive.content })

        val declarations = body["tools"]!!.jsonArray.first().jsonObject["functionDeclarations"]!!
            .jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }
        assertEquals(listOf("alpha_tool", "beta_tool"), declarations)

        val inline = contents.first()["parts"]!!.jsonArray
            .map { it.jsonObject }.first { it.containsKey("inlineData") }["inlineData"]!!.jsonObject
        assertEquals("image/png", inline["mimeType"]!!.jsonPrimitive.content)
        assertEquals("AAAA", inline["data"]!!.jsonPrimitive.content)

        assertEquals("fixture", header("x-goog-api-key"))
    }

    // ---- 5. Claude cache_control：开 / 关都落在序列化后的请求体上 ----

    @Test
    fun `claude prompt caching writes cache control into the final serialized body`() = runBlocking {
        gateway.respond(ScriptedResponse.sse("event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n"))
        ClaudeProvider(gateway.client)
            .streamText(
                ProviderSetting.Claude(
                    apiKey = "fixture",
                    baseUrl = "https://api.anthropic.com/v1",
                    promptCaching = true,
                ),
                systemAndUserWithImage(),
                params("claude-sonnet-4"),
            )
            .collectChunks()

        val body = sentBody()
        // 顶层 cache_control：让 Anthropic 自动管理缓存断点
        val topLevel = body["cache_control"]!!.jsonObject
        assertEquals("ephemeral", topLevel["type"]!!.jsonPrimitive.content)

        // 系统提示最后一个 block 带 cache_control
        val systemLast = body["system"]!!.jsonArray.last().jsonObject
        assertEquals("ephemeral", systemLast["cache_control"]!!.jsonObject["type"]!!.jsonPrimitive.content)

        // 工具数组最后一个带 cache_control，其余工具不带
        val tools = body["tools"]!!.jsonArray.map { it.jsonObject }
        assertTrue("最后一个工具必须带 cache_control", tools.last().containsKey("cache_control"))
        assertFalse("第一个工具不应带 cache_control", tools.first().containsKey("cache_control"))
    }

    @Test
    fun `claude prompt caching off leaves every cache control out of the final body`() = runBlocking {
        gateway.respond(ScriptedResponse.sse("event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n"))
        ClaudeProvider(gateway.client)
            .streamText(
                ProviderSetting.Claude(
                    apiKey = "fixture",
                    baseUrl = "https://api.anthropic.com/v1",
                    promptCaching = false,
                ),
                systemAndUserWithImage(),
                params("claude-sonnet-4"),
            )
            .collectChunks()

        val body = sentBody()
        assertFalse("关闭缓存后不应出现顶层 cache_control", body.containsKey("cache_control"))
        body["system"]?.jsonArray?.forEach { block ->
            assertFalse("system block 不应带 cache_control", block.jsonObject.containsKey("cache_control"))
        }
        body["tools"]?.jsonArray?.forEach { tool ->
            assertFalse("tool 不应带 cache_control", tool.jsonObject.containsKey("cache_control"))
        }
        Unit
    }

    // ---- 6. 记忆召回只改最新用户消息：Responses / Claude / Gemini 的前缀字节稳定性 ----

    private val history = listOf(
        UIMessage(role = MessageRole.SYSTEM, parts = listOf(UIMessagePart.Text("稳定的系统人设"))),
        UIMessage.user("历史问题一"),
        UIMessage.assistant("历史回答一"),
    )

    private sealed class PrefixTarget {
        data object Responses : PrefixTarget()
        data object Claude : PrefixTarget()
        data object Google : PrefixTarget()
    }

    private suspend fun capture(target: PrefixTarget, lastUser: UIMessage): String {
        when (target) {
            PrefixTarget.Responses -> {
                gateway.respond(ScriptedResponse.sse("data: [DONE]\n\n"))
                OpenAIProvider(gateway.client)
                    .streamText(
                        ProviderSetting.OpenAI(
                            apiKey = "fixture",
                            baseUrl = "https://api.openai.com/v1",
                            useResponseApi = true,
                        ),
                        history + lastUser,
                        params("gpt-5", tools = emptyList()),
                    )
                    .collectChunks()
            }
            PrefixTarget.Claude -> {
                gateway.respond(ScriptedResponse.sse("event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n"))
                ClaudeProvider(gateway.client)
                    .streamText(
                        ProviderSetting.Claude(apiKey = "fixture", baseUrl = "https://api.anthropic.com/v1"),
                        history + lastUser,
                        params("claude-sonnet-4", tools = emptyList()),
                    )
                    .collectChunks()
            }
            PrefixTarget.Google -> {
                gateway.respond(
                    ScriptedResponse.sse(
                        "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"ok\"}]},\"finishReason\":\"STOP\"}]}\n\n",
                    ),
                )
                GoogleProvider(gateway.client)
                    .streamText(
                        ProviderSetting.Google(
                            apiKey = "fixture",
                            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
                        ),
                        history + lastUser,
                        params("gemini-2.5-flash", tools = emptyList()),
                    )
                    .collectChunks()
            }
        }
        return gateway.lastBody()
    }

    private suspend fun assertMemoryOnlyRewritesLatestUser(target: PrefixTarget) {
        val plain = capture(target, UIMessage.user("最后一轮问题：标记甲"))
        val withMemory = capture(
            target,
            UIMessage.user("最后一轮问题：标记甲\n\n<memory>用户是 Android 开发者</memory>"),
        )

        assertNotEqualBody(plain, withMemory)
        assertTrue("带记忆的请求必须包含记忆段", withMemory.contains("<memory>用户是 Android 开发者</memory>"))
        assertFalse("不带记忆的请求不应出现记忆段", plain.contains("<memory>"))

        // 分叉点必须是最新一条用户消息：系统提示与历史在两份字节里逐字一致
        val marker = "最后一轮问题"
        val plainPrefix = plain.substring(0, plain.indexOf(marker))
        val memoryPrefix = withMemory.substring(0, withMemory.indexOf(marker))
        assertEquals("前缀（系统提示 + 历史）必须字节级一致", plainPrefix, memoryPrefix)
    }

    @Test
    fun `responses memory injection leaves the earlier prefix bytes untouched`() = runBlocking {
        assertMemoryOnlyRewritesLatestUser(PrefixTarget.Responses)
    }

    @Test
    fun `claude memory injection leaves the earlier prefix bytes untouched`() = runBlocking {
        assertMemoryOnlyRewritesLatestUser(PrefixTarget.Claude)
    }

    @Test
    fun `google memory injection leaves the earlier prefix bytes untouched`() = runBlocking {
        assertMemoryOnlyRewritesLatestUser(PrefixTarget.Google)
    }

    private fun assertNotEqualBody(a: String, b: String) {
        assertTrue("两份请求体不应完全相同", a != b)
    }

    @Test
    fun `same conversation serializes to the same bytes twice on every protocol`() = runBlocking {
        val targets = listOf(PrefixTarget.Responses, PrefixTarget.Claude, PrefixTarget.Google)
        val lastUser = UIMessage.user("最后一轮问题：标记甲")
        targets.forEach { target ->
            val first = capture(target, lastUser)
            val second = capture(target, lastUser)
            assertEquals("同一输入必须逐字节一致", first, second)
            assertNotNull(first)
        }
    }
}
