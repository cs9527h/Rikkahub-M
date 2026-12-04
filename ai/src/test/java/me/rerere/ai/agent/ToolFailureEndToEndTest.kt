package me.rerere.ai.agent

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.util.HttpException
import me.rerere.ai.util.parseToolFailureSummaryFromOutput
import me.rerere.common.android.Logging
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * RM-056 端到端失败链路：工具抛生产传输层会抛出的异常 → AgentLoop 捕获 → 只把分类后的短文案
 * 放回上下文 → UI 摘要解析出「原因 + 下一步 + 类型」。
 *
 * 断言三件事：
 * 1. 回到模型的工具结果里只有分类文案，异常 message / 响应体 / URL / 设备路径 / 入参正文 / 堆栈都不出现；
 * 2. 每种失败都能解析出非空的 reason 与 action（不是只显示一句「失败」）；
 * 3. 落日志的诊断也不带 token / 响应体 / 入参正文。
 *
 * 这里的假工具抛出的是生产 HTTP / 传输层对应的异常类型（[HttpException] 带状态码、
 * [IOException] 子类），与真实 MCP / 供应商传输层向上抛的形态一致；真实 MCP server 的握手与
 * 401/超时真机端到端属于外部验收阻塞，见 docs/audit 验收文档。
 */
class ToolFailureEndToEndTest {

    private val model = Model(modelId = "test-model")
    private val secretToken = "sk-live-abc123"
    private val internalHost = "internal.example.com"
    private val devicePath = "/data/user/0/me.rerere/rikkahub/db/secret.db"

    @Before
    fun clearLogs() {
        Logging.clear()
    }

    private data class Scenario(
        val label: String,
        val error: Throwable,
        val reasonContains: String,
        val actionContains: String? = null,
    )

    private fun scenarios(): List<Scenario> = listOf(
        Scenario(
            "401 未授权",
            HttpException("Unauthorized body={\"token\":\"$secretToken\"}", statusCode = 401),
            "authorization required",
            "re-authorize",
        ),
        Scenario(
            "403 禁止访问",
            HttpException("Forbidden $devicePath", statusCode = 403),
            "authorization required",
            "re-authorize",
        ),
        Scenario(
            "429 可重试限流",
            HttpException("rate limited $internalHost", statusCode = 429, retryable = true),
            "rate limited",
            "Wait for the rate limit window",
        ),
        Scenario(
            "429 额度为零",
            HttpException("Requests per Minute (actual/limit): 0/0", statusCode = 429, retryable = false),
            "rate limited",
            "will not help",
        ),
        Scenario(
            "400 参数被拒",
            HttpException("bad arguments {\"path\":\"$devicePath\"}", statusCode = 400),
            "request rejected as invalid",
            "Fix the tool arguments",
        ),
        Scenario(
            "5xx 服务端故障",
            HttpException("upstream 503 body=oops", statusCode = 503),
            "server error",
            "Retry later",
        ),
        Scenario(
            "超时",
            SocketTimeoutException("timed out connecting to $internalHost"),
            "timed out",
            "Retry once",
        ),
        Scenario(
            "DNS 解析失败",
            UnknownHostException(internalHost),
            "network unreachable",
            "Check connectivity",
        ),
        Scenario(
            "连接被拒",
            ConnectException("connect refused $internalHost:8443"),
            "network unreachable",
            "Check connectivity",
        ),
        Scenario(
            "缺少权限",
            SecurityException("permission denied for $devicePath"),
            "permission denied",
            "grant it",
        ),
        Scenario(
            "未预期异常",
            RuntimeException("body={\"token\":\"$secretToken\"} url=https://$internalHost?key=$secretToken path=$devicePath"),
            "unexpected error",
            "Report the error type",
        ),
    )

    @Test
    fun `every failure class reaches the model as an actionable classified copy with no leak`() = runTest {
        scenarios().forEach { scenario ->
            val provider = FakeProvider()
            val tools = listOf(
                Tool(
                    name = "mcp__notes__lookup",
                    description = "lookup",
                    execute = { throw scenario.error },
                ),
            )
            provider.stream {
                toolCall("call-1", "mcp__notes__lookup", """{"q":"$secretToken"}""")
                finish()
            }
            provider.stream {
                text("answered")
                finish()
            }

            val request = AgentRequest(
                provider = provider,
                providerSetting = ProviderSetting.OpenAI(),
                messages = listOf(UIMessage.user("hi")),
                tools = tools,
                stream = true,
                retry = RetryPolicy.NONE,
            )
            val events = runAgent(request, RecordingHooks(model)).toList()
            val finished = events.last() as AgentEvent.Finished

            val tool = finished.message.getTools().single { it.toolCallId == "call-1" }
            val output = tool.output.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }

            // 卡片摘要：原因 + 下一步 + 类型都解析得出来
            val summary = parseToolFailureSummaryFromOutput(output)
            assertNotNull(scenario.label, summary)
            assertTrue(scenario.label, summary!!.reason.isNotBlank())
            assertTrue(scenario.label, summary.action.isNotBlank())
            assertTrue(scenario.label, summary.type.isNotBlank())
            assertTrue(scenario.label, output.contains(scenario.reasonContains))
            scenario.actionContains?.let {
                assertTrue(scenario.label, output.contains(it))
            }

            // 回到模型的第二条请求里，工具结果同样不能带泄漏内容
            val secondRequest = provider.requests[1]
            val contextTool = secondRequest.messages.last().getTools().single { it.toolCallId == "call-1" }
            val contextOutput = contextTool.output.filterIsInstance<UIMessagePart.Text>()
                .joinToString("") { it.text }
            assertContextClean(scenario.label, contextOutput)
            // 入参正文（含 token）不回显到结果里
            assertFalse(scenario.label, contextOutput.contains(secretToken))

            // 日志诊断只保留类型与堆栈帧，不保留 message 里的 token / 主机 / 路径 / 响应体
            val logged = Logging.getTextLogs().joinToString("\n") { it.message }
            assertLogClean(scenario.label + " [log]", logged)
        }
    }

    @Test
    fun `unknown tool and invalid arguments do not echo the raw input`() = runTest {
        val provider = FakeProvider()
        var executed = false
        val tools = listOf(
            Tool(name = "search", description = "search", execute = {
                executed = true
                listOf(UIMessagePart.Text("ok"))
            }),
        )
        provider.stream {
            toolCall("call-1", "search", "{\"q\":\"$secretToken\"")
            toolCall("call-2", "missing_tool")
            finish()
        }
        provider.stream {
            text("ok")
            finish()
        }

        val finished = runAgent(
            AgentRequest(
                provider = provider,
                providerSetting = ProviderSetting.OpenAI(),
                messages = listOf(UIMessage.user("hi")),
                tools = tools,
            ),
            RecordingHooks(model),
        ).toList().last() as AgentEvent.Finished

        val badArgs = finished.message.getTools().single { it.toolCallId == "call-1" }
            .output.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }
        assertTrue(badArgs.contains("arguments are not valid JSON"))
        assertFalse(badArgs.contains(secretToken))
        assertFalse(badArgs.contains("{\"q\""))

        val unknown = finished.message.getTools().single { it.toolCallId == "call-2" }
            .output.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }
        assertTrue(unknown.contains("not found in this turn"))
        assertFalse(unknown.contains(secretToken))
        assertFalse(executed)
    }

    /**
     * #638：工具执行结果必须能到达 hooks，且只带「成功与否 + 耗时」。
     * 失败（含未找到工具、参数非法）计一次 false，成功计一次 true，回调次数与真实执行次数一致。
     */
    @Test
    fun `tool execution outcome reaches hooks without names or arguments`() = runTest {
        val provider = FakeProvider()
        val recorded = mutableListOf<Pair<Boolean, Long>>()
        val tools = listOf(
            Tool(name = "ok_tool", description = "ok", execute = { listOf(UIMessagePart.Text("done")) }),
            Tool(name = "boom_tool", description = "boom", execute = { throw IllegalStateException(secretToken) }),
        )
        val hooks = RecordingHooks(model) { success, duration -> recorded += success to duration }
        provider.stream {
            toolCall("call-1", "ok_tool")
            toolCall("call-2", "boom_tool", """{"q":"$secretToken"}""")
            toolCall("call-3", "missing_tool")
            finish()
        }
        provider.stream {
            text("answered")
            finish()
        }

        runAgent(
            AgentRequest(
                provider = provider,
                providerSetting = ProviderSetting.OpenAI(),
                messages = listOf(UIMessage.user("hi")),
                tools = tools,
                stream = true,
                retry = RetryPolicy.NONE,
            ),
            hooks,
        ).toList()

        assertEquals(listOf(true, false, false), recorded.map { it.first })
        assertTrue(recorded.all { it.second >= 0 })
    }

    /** 回到模型的工具结果：连堆栈帧、响应体痕迹都不能带。 */
    private fun assertContextClean(label: String, text: String) {
        assertFalse(label, text.contains(secretToken))
        assertFalse(label, text.contains(internalHost))
        assertFalse(label, text.contains(devicePath))
        assertFalse(label, text.contains("at me.rerere"))
        assertFalse(label, text.contains("stackTrace"))
        assertFalse(label, text.contains("body="))
    }

    /** 落日志的诊断：[formatExceptionForLog] 有意保留类型与堆栈帧，这里只查 message 里的敏感载荷。 */
    private fun assertLogClean(label: String, text: String) {
        assertFalse(label, text.contains(secretToken))
        assertFalse(label, text.contains(internalHost))
        assertFalse(label, text.contains(devicePath))
        assertFalse(label, text.contains("body="))
    }

    // ---- 与 AgentLoopTest 同源的测试替身 ----

    private class FakeProvider : Provider<ProviderSetting> {
        data class Request(val messages: List<UIMessage>, val params: TextGenerationParams)

        val requests = mutableListOf<Request>()
        private val streams = ArrayDeque<suspend FlowCollector<StreamChunk>.() -> Unit>()

        fun stream(block: suspend FlowCollector<StreamChunk>.() -> Unit) {
            streams += block
        }

        override suspend fun listModels(providerSetting: ProviderSetting): List<Model> = emptyList()

        override suspend fun generateText(
            providerSetting: ProviderSetting,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): TextGenerationResult {
            requests += Request(messages, params)
            return TextGenerationResult(
                id = "result",
                model = "test-model",
                message = UIMessage(role = MessageRole.ASSISTANT, parts = emptyList()),
            )
        }

        override suspend fun streamText(
            providerSetting: ProviderSetting,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): Flow<StreamChunk> {
            requests += Request(messages, params)
            val block = streams.removeFirst()
            return flow { block() }
        }
    }

    private class RecordingHooks(
        private val model: Model,
        private val onExecuted: (success: Boolean, durationMs: Long) -> Unit = { _, _ -> },
    ) : AgentHooks {
        override suspend fun prepareStep(messages: List<UIMessage>): StepRequest =
            StepRequest(messages, TextGenerationParams(model = model))

        override suspend fun finishStep(message: UIMessage, newPartsFrom: Int): UIMessage = message

        override suspend fun onToolExecuted(success: Boolean, durationMs: Long) {
            onExecuted(success, durationMs)
        }
    }

    private suspend fun FlowCollector<StreamChunk>.toolCall(id: String, name: String, input: String = "{}") {
        emit(StreamChunk.ToolCallStart(id, name))
        emit(StreamChunk.ToolCallDelta(id, inputDelta = input))
        emit(StreamChunk.ToolCallEnd(id))
    }

    private suspend fun FlowCollector<StreamChunk>.text(text: String, id: String = "text") {
        emit(StreamChunk.TextStart(id))
        emit(StreamChunk.TextDelta(id, text))
        emit(StreamChunk.TextEnd(id))
    }

    private suspend fun FlowCollector<StreamChunk>.finish() {
        emit(StreamChunk.Finish(finishReason = "stop"))
    }
}
