package me.rerere.rikkahub.data.ai.mcp

/**
 * 列表展示用的 MCP 状态：把「启用态」与「连接态」彻底分开。
 *
 * 运行时 [McpStatus] 只反映连接层最近一次握手/同步结果；界面状态还要叠加
 * 用户开关、配置完整性与运行时可用性。判定规则全部集中在 [classifyMcpStatus]，
 * 纯函数、无 Android 依赖，可直接用 JVM 单测覆盖全部状态与优先级。
 */
enum class McpUiState {
    /** initialize + tools/list 都成功；只有运行时真的连上才允许显示绿色。 */
    Connected,

    /** 正在连接 / 授权中 / 等待重连。 */
    Connecting,

    /** 配置不完整：缺地址、缺凭据、地址非法，或已被内置能力覆盖。 */
    NeedsConfig,

    /** 需要用户完成 OAuth 授权。 */
    NeedsAuthorization,

    /** 最近一次连接 / 同步失败。 */
    Failed,

    /** 当前设备缺少运行依赖（例如 stdio 需要的 Node 运行时）。 */
    UnsupportedRuntime,

    /** 用户在开关上禁用；不参与连接判定，也绝不显示绿色。 */
    Disabled,
}

/** 状态机输入：只喂界面判定需要的事实，不暴露运行时内部细节。 */
data class McpStatusInput(
    val enabled: Boolean,
    /** 连接前可判定的配置缺口；null 表示配置完整。 */
    val configIssue: McpConfigIssue?,
    /** 当前平台是否具备该条目所需运行时；false 时不发起连接。 */
    val runtimeAvailable: Boolean,
    /** 连接层最近一次上报的状态；null 表示还没有任何运行时结果。 */
    val runtime: McpStatus?,
)

/**
 * 状态优先级（从高到低）：
 * 1. [McpUiState.Disabled] —— 开关关掉后不再参与连接判定；
 * 2. [McpUiState.UnsupportedRuntime] —— 平台跑不起来，不发起请求；
 * 3. [McpUiState.NeedsAuthorization] —— OAuth 流程未完成；
 * 4. [McpUiState.NeedsConfig] —— 配置缺口优先于历史失败，避免「待填 Key」被红错盖住；
 * 5. [McpUiState.Connecting] —— 正在握手 / 授权 / 重连；
 * 6. [McpUiState.Connected] —— 仅当运行时明确上报 [McpStatus.Connected]；
 * 7. [McpUiState.Failed] —— 最近一次结果是错误；
 * 8. 启用且配置完整、尚无运行时结果时，按连接中处理。
 *
 * 注意：`enabled = true` 本身永远不会输出 [McpUiState.Connected]；绿色只能来自真实握手成功。
 */
fun classifyMcpStatus(input: McpStatusInput): McpUiState {
    if (!input.enabled) return McpUiState.Disabled
    if (!input.runtimeAvailable) return McpUiState.UnsupportedRuntime
    if (input.configIssue == McpConfigIssue.UNSUPPORTED_RUNTIME) return McpUiState.UnsupportedRuntime
    if (input.runtime == McpStatus.NeedsAuthorization) return McpUiState.NeedsAuthorization
    if (input.configIssue != null) return McpUiState.NeedsConfig
    return when (input.runtime) {
        McpStatus.Connecting,
        McpStatus.Authorizing,
        is McpStatus.Reconnecting -> McpUiState.Connecting

        McpStatus.Connected -> McpUiState.Connected
        is McpStatus.Error -> McpUiState.Failed
        is McpStatus.NotConfigured -> McpUiState.NeedsConfig
        // 启用、配置完整、尚无运行时结果：等待首次连接。
        null,
        McpStatus.Idle -> McpUiState.Connecting
    }
}

/**
 * 当前平台是否具备该配置的运行时。
 *
 * Android 端只实现了 SSE / Streamable HTTP 两种远端传输；stdio 子进程需要本机
 * Node 等运行时，当前环境不具备，不应发起连接。
 */
internal fun McpServerConfig.runtimeAvailable(): Boolean = when (this) {
    is McpServerConfig.SseTransportServer,
    is McpServerConfig.StreamableHTTPServer -> true
}
