package me.rerere.rikkahub.data.ai.mcp

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.modelcontextprotocol.kotlin.sdk.shared.Transport
import io.modelcontextprotocol.kotlin.sdk.shared.TransportSendOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.EmptyResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.InitializeResult
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCError
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCMessage
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCRequest
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCResponse
import io.modelcontextprotocol.kotlin.sdk.types.ListToolsResult
import io.modelcontextprotocol.kotlin.sdk.types.RPCError
import io.modelcontextprotocol.kotlin.sdk.types.RequestResult
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.Tool
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.oauth.OAuthHttpClient
import me.rerere.oauth.OAuthLoopbackCallbackServer
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.data.datastore.SettingsStore
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout
import java.io.File
import java.io.IOException
import kotlin.uuid.Uuid

/**
 * RM-056 生产链路：配置变更 → 连接 → 工具目录（含分页）→ 工具调用 → 断线重连 → 取消。
 *
 * 走真实的 MCP Kotlin SDK Client 与生产 [McpSessionRegistry] 状态机，只把「连接层」换成
 * 进程内的假服务器（[Transport] 接缝），所以不会因为测试网络而漏掉握手、会话与错误分类。
 * 真实 HTTP 线协议（SSE / Streamable HTTP 帧）不在本用例范围内，见验收文档的未验证项。
 */
class McpSessionRegistryIntegrationTest {
    @get:Rule
    val temp = TemporaryFolder()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(60)

    private var storeScope: CoroutineScope? = null
    private val appScope = AppScope()

    @Before
    fun setUp() {
        // AppScope 跑在 Dispatchers.Main；JVM 单测没有主线程，换成 Default 才能执行重连任务
        Dispatchers.setMain(Dispatchers.Default)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        appScope.cancel()
        runBlocking { storeScope?.coroutineContext?.job?.cancelAndJoin() }
    }

    private suspend fun store(): SettingsStore {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { storeScope = it }
        return SettingsStore(
            PreferenceDataStoreFactory.create(scope = scope) {
                File(temp.root, "settings.preferences_pb")
            },
            scope,
        )
    }

    private fun config(name: String = "fake"): McpServerConfig = McpServerConfig.StreamableHTTPServer(
        id = Uuid.random(),
        commonOptions = McpCommonOptions(name = name),
        url = "https://fake.local/mcp",
    )

    private fun registry(
        store: SettingsStore,
        server: FakeMcpServer,
    ): McpSessionRegistry {
        val okHttp = OkHttpClient()
        val statusStore = McpStatusStore()
        val oauth = McpOAuthCoordinator(
            settingsStore = store,
            appScope = appScope,
            oauthClient = OAuthHttpClient(okHttp),
            // 授权发现走离线桩：本用例只验证 401 归类，不触网
            discoveryClient = McpOAuthDiscoveryClient(okHttp) { throw IOException("offline") },
            callbackServer = OAuthLoopbackCallbackServer(port = 0),
            authorizationLauncher = { _, _ -> },
            updateStatus = statusStore::update,
        )
        return McpSessionRegistry(
            settingsStore = store,
            appScope = appScope,
            httpClient = io.ktor.client.HttpClient(io.ktor.client.engine.okhttp.OkHttp),
            oauthCoordinator = oauth,
            statusStore = statusStore,
            transportFactory = { FakeServerTransport(server) },
        )
    }

    @Test
    fun `connects reads a paginated catalog and calls a tool`() = runBlocking {
        val store = store()
        val serverConfig = config()
        store.update { it.copy(mcpServers = listOf(serverConfig)) }
        store.awaitLoaded()

        val server = FakeMcpServer(tools = listOf(tool("alpha"), tool("beta"), tool("gamma")))
        val registry = registry(store, server)

        registry.addClient(serverConfig)
        assertEquals(McpStatus.Connected, registry.getStatus(serverConfig.id).first())
        val client = registry.getClient(serverConfig.id)
        assertTrue("握手完成后才公开 Client", client != null)

        // 目录按 nextCursor 取完三页，并写回设置（用户开关保留）
        val synced = store.settingsFlow.value.mcpServers.single()
        assertEquals(listOf("alpha", "beta", "gamma"), synced.commonOptions.tools.map { it.name })
        assertEquals(listOf(null, "page-2", "page-3"), server.listCursors)

        val result = registry.callTool(serverConfig.id, "alpha", buildJsonObject { put("q", "hi") })
        assertEquals(1, result.content.size)
        assertEquals("called alpha", (result.content.single() as TextContent).text)
        assertEquals(listOf("alpha" to """{"q":"hi"}"""), server.calls)
    }

    @Test
    fun `a transport failure reconnects with a fresh client`() = runBlocking {
        val store = store()
        val serverConfig = config()
        store.update { it.copy(mcpServers = listOf(serverConfig)) }
        store.awaitLoaded()

        val server = FakeMcpServer(tools = listOf(tool("alpha")))
        val registry = registry(store, server)
        registry.addClient(serverConfig)
        val firstClient = registry.getClient(serverConfig.id)!!

        // 连接断开：状态先变成 Reconnecting，退避后自动建新连接
        server.transports.single().fail(IOException("socket closed"))
        assertEquals(
            McpStatus.Reconnecting(1, 5),
            withTimeout(5_000) { registry.getStatus(serverConfig.id).first { it is McpStatus.Reconnecting } },
        )
        assertEquals(
            McpStatus.Connected,
            withTimeout(10_000) {
                registry.getStatus(serverConfig.id).first { it == McpStatus.Connected }
            },
        )
        assertEquals(2, server.transports.size)
        assertNotSame(firstClient, registry.getClient(serverConfig.id))
        assertEquals("called alpha", (registry.callTool(serverConfig.id, "alpha", JsonObject(emptyMap())).content.single() as TextContent).text)
    }

    @Test
    fun `an unauthorized catalog request surfaces as needs authorization`() = runBlocking {
        val store = store()
        val serverConfig = config()
        store.update { it.copy(mcpServers = listOf(serverConfig)) }
        store.awaitLoaded()

        val server = FakeMcpServer(tools = listOf(tool("alpha"))).apply { rejectWith401 = true }
        val registry = registry(store, server)

        registry.addClient(serverConfig)

        assertEquals(McpStatus.NeedsAuthorization, registry.getStatus(serverConfig.id).first())
        assertEquals(null, registry.getClient(serverConfig.id))
    }

    @Test
    fun `cancelling a tool call stops waiting instead of reporting a failure`() = runBlocking {
        val store = store()
        val serverConfig = config()
        store.update { it.copy(mcpServers = listOf(serverConfig)) }
        store.awaitLoaded()

        val server = FakeMcpServer(tools = listOf(tool("slow"))).apply { blockCalls = true }
        val registry = registry(store, server)
        registry.addClient(serverConfig)

        var failure: Throwable? = null
        val job = launch {
            try {
                registry.callTool(serverConfig.id, "slow", JsonObject(emptyMap()))
            } catch (e: Throwable) {
                failure = e
            }
        }
        // 等调用真的发到服务器再取消
        withTimeout(5_000) { while (!server.callStarted) delay(10) }
        job.cancelAndJoin()

        assertTrue("取消必须向上传播", failure is kotlinx.coroutines.CancellationException)
    }

    private fun tool(name: String) = Tool(name = name, inputSchema = ToolSchema(), description = "$name tool")
}

/** 进程内的 MCP 服务器：按协议回答 initialize / tools.list / tools.call。 */
private class FakeMcpServer(tools: List<Tool>) {
    private val allTools = tools
    val transports = mutableListOf<FakeServerTransport>()
    val listCursors = mutableListOf<String?>()
    val calls = mutableListOf<Pair<String, String?>>()
    var rejectWith401 = false
    var blockCalls = false
    @Volatile var callStarted = false

    fun attach(transport: FakeServerTransport) {
        synchronized(transports) { transports += transport }
    }

    suspend fun handle(request: JSONRPCRequest): JSONRPCMessage? {
        return when (request.method) {
            "initialize" -> response(
                request,
                InitializeResult(
                    protocolVersion = "2025-06-18",
                    capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = false)),
                    serverInfo = Implementation(name = "fake", version = "1.0"),
                ),
            )

            "tools/list" -> {
                if (rejectWith401) {
                    return JSONRPCError(
                        id = request.id,
                        error = RPCError(-32001, "401 unauthorized: token expired", null),
                    )
                }
                val cursor = (request.params as? JsonObject)?.get("cursor")?.jsonPrimitive?.contentOrNull
                listCursors += cursor
                val page = when (cursor) {
                    null -> 0
                    "page-2" -> 1
                    "page-3" -> 2
                    else -> error("unexpected cursor $cursor")
                }
                val slice = allTools.getOrNull(page)?.let { listOf(it) }.orEmpty()
                val next = when (page) {
                    0 -> "page-2"
                    1 -> "page-3"
                    else -> null
                }
                response(request, ListToolsResult(tools = slice, nextCursor = next))
            }

            "tools/call" -> {
                val params = request.params as? JsonObject
                val name = params?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
                val arguments = params?.get("arguments")?.toString()
                calls += name to arguments
                callStarted = true
                if (blockCalls) awaitCancellation()
                response(
                    request,
                    CallToolResult(
                        content = listOf(TextContent(text = "called $name")),
                        isError = false,
                    ),
                )
            }

            "ping" -> response(request, EmptyResult())
            else -> JSONRPCError(
                id = request.id,
                error = RPCError(-32601, "Method not found: ${request.method}", null),
            )
        }
    }

    private fun response(request: JSONRPCRequest, result: RequestResult) =
        JSONRPCResponse(id = request.id, result = result)
}

/** 把 SDK 的 JSON-RPC 请求直接交给假服务器；响应异步回投，避免在 send 里重入等待方。 */
private class FakeServerTransport(private val server: FakeMcpServer) : Transport {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var onMessageHandler: (suspend (JSONRPCMessage) -> Unit)? = null
    private var onCloseHandler: (() -> Unit)? = null
    private var onErrorHandler: ((Throwable) -> Unit)? = null
    @Volatile private var closed = false

    init {
        server.attach(this)
    }

    override suspend fun start() = Unit

    override suspend fun send(message: JSONRPCMessage, options: TransportSendOptions?) {
        val request = message as? JSONRPCRequest ?: return
        val response = server.handle(request) ?: return
        val deliver = onMessageHandler ?: return
        scope.launch {
            // 让客户端先把这次请求登记进等待表，再回响应
            delay(1)
            if (!closed) deliver(response)
        }
    }

    override suspend fun close() {
        closed = true
        scope.cancel()
        onCloseHandler?.invoke()
    }

    override fun onClose(block: () -> Unit) {
        onCloseHandler = block
    }

    override fun onError(handler: (Throwable) -> Unit) {
        onErrorHandler = handler
    }

    override fun onMessage(block: suspend (JSONRPCMessage) -> Unit) {
        onMessageHandler = block
    }

    fun fail(error: Throwable) {
        onErrorHandler?.invoke(error)
    }
}
