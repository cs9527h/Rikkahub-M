package me.rerere.rikkahub.data.ai.mcp

sealed class McpStatus {
    data object Idle : McpStatus()
    data object Connecting : McpStatus()
    data object Connected : McpStatus()
    data class Reconnecting(val attempt: Int, val maxAttempts: Int) : McpStatus()

    /**
     * 连接/同步出错。
     *
     * @param message 服务端或底层返回的原始摘要，只用于详情展开，不直接作为列表主文案
     * @param detail 完整错误信息（含 cause 链与堆栈），用于展开查看与复制；无异常来源时为 null
     * @param code 结构化错误分类，界面据此展示本地化的可操作提示
     */
    data class Error(
        val message: String,
        val detail: String? = null,
        val code: McpErrorCode = McpErrorCode.UNKNOWN,
    ) : McpStatus() {
        companion object {
            fun from(
                throwable: Throwable,
                fallbackMessage: String? = null,
                code: McpErrorCode = McpErrorCode.UNKNOWN,
            ): Error {
                val summary = throwable.message?.takeIf { it.isNotBlank() }
                    ?: fallbackMessage
                    ?: throwable.javaClass.simpleName
                return Error(
                    message = summary,
                    detail = throwable.stackTraceToString(),
                    code = if (code == McpErrorCode.UNKNOWN) classify(throwable) else code,
                )
            }
        }
    }

    /** 服务器返回 401，需要用户完成 OAuth 授权。 */
    data object NeedsAuthorization : McpStatus()

    /** 正在进行 OAuth 授权流程（等待浏览器回调 / 交换令牌）。 */
    data object Authorizing : McpStatus()

    /** 用户关闭了开关；不连接、不注入工具。 */
    data object Disabled : McpStatus()

    /**
     * 配置还不完整，连接根本没开始（缺地址、缺凭据、缺运行时）。
     *
     * 这是正常中间状态，不是故障：界面用中性色 + 明确的下一步入口，而不是错误红。
     */
    data class NotConfigured(val issue: McpConfigIssue) : McpStatus()

    val isConnected: Boolean
        get() = this == Connected

    companion object {
        private fun classify(throwable: Throwable): McpErrorCode {
            val chain = generateSequence(throwable) { it.cause }.toList()
            val message = chain.mapNotNull { it.message }.joinToString(" ").lowercase()
            return when {
                message.contains("401") ||
                    message.contains("unauthorized") ||
                    message.contains("invalid_token") ||
                    message.contains("invalid access token") ||
                    message.contains("missing or invalid") -> McpErrorCode.UNAUTHORIZED

                message.contains("timeout") ||
                    message.contains("timed out") ||
                    message.contains("超时") -> McpErrorCode.TIMEOUT

                message.contains("unable to resolve host") ||
                    message.contains("unknownhost") ||
                    message.contains("no address associated") -> McpErrorCode.NETWORK

                message.contains("cleartext") -> McpErrorCode.INSECURE_TRANSPORT

                message.contains("无法发现") -> McpErrorCode.OAUTH_NOT_SUPPORTED

                message.contains("http 4") || message.contains("http 5") -> McpErrorCode.HTTP

                message.contains("client_id") ||
                    message.contains("动态注册") ||
                    message.contains("registration_endpoint") -> McpErrorCode.OAUTH_NOT_SUPPORTED

                message.contains("illegal url") ||
                    message.contains("invalid url") ||
                    message.contains("url is empty") -> McpErrorCode.INVALID_URL

                message.contains("json") ||
                    message.contains("serialize") ||
                    message.contains("parse") ||
                    message.contains("未返回任何工具") ||
                    message.contains("no tools exposed") -> McpErrorCode.PROTOCOL

                message.contains("failed to connect") -> McpErrorCode.NETWORK

                else -> McpErrorCode.UNKNOWN
            }
        }
    }
}

/** 列表/详情统一使用的展示类别；绿色只对应 [McpStatusKind.CONNECTED]。 */
enum class McpStatusKind {
    DISABLED,
    NOT_CONNECTED,
    CONNECTING,
    NEEDS_AUTH,
    CONNECTED,
    FAILED,
    NOT_CONFIGURED,
}

/** 开关状态优先于运行时状态：关了就是 Disabled，不能显示上一次的连接结果。 */
fun McpStatus.kind(enabled: Boolean): McpStatusKind = when {
    !enabled -> McpStatusKind.DISABLED
    this == McpStatus.Connected -> McpStatusKind.CONNECTED
    this == McpStatus.Connecting ||
        this == McpStatus.Authorizing ||
        this is McpStatus.Reconnecting -> McpStatusKind.CONNECTING

    this == McpStatus.NeedsAuthorization -> McpStatusKind.NEEDS_AUTH
    this is McpStatus.NotConfigured -> McpStatusKind.NOT_CONFIGURED
    this is McpStatus.Error -> McpStatusKind.FAILED
    else -> McpStatusKind.NOT_CONNECTED
}

/** 配置不完整的具体原因，用于展示对应入口（填凭据 / 改地址 / 安装运行时）。 */
enum class McpConfigIssue {
    MISSING_URL,
    MISSING_CREDENTIAL,
    INVALID_URL,
    UNSUPPORTED_RUNTIME,
    COVERED_BY_NATIVE,
}

/** 结构化错误分类，界面按它选择本地化文案；原始异常只放在可展开的详情里。 */
enum class McpErrorCode {
    UNAUTHORIZED,
    INVALID_URL,
    NETWORK,
    TIMEOUT,
    HTTP,
    PROTOCOL,
    INSECURE_TRANSPORT,
    OAUTH_NOT_SUPPORTED,
    MISSING_RUNTIME,
    UNKNOWN,
}

/** 错误文本里被抹掉的凭据占位符。 */
internal const val MCP_REDACTED_CREDENTIAL = "***"

/**
 * 把错误文本里出现的预制凭据抹掉。
 *
 * Exa / Tavily / Firecrawl 这类预制项按官方约定把 Key 放在 query 或路径里，异常消息（以及用户
 * 能展开、能复制的详情）常常整段带上请求 URL；直接展示或复制等于把凭据写进日志和剪贴板。
 * 连接的配置就是凭据来源，所以脱敏只需要这一份 config。
 */
internal fun McpStatus.Error.redactedFor(config: McpServerConfig): McpStatus.Error {
    val secret = config.commonOptions.presetAuth?.credential?.takeIf { it.isNotBlank() } ?: return this
    fun scrub(text: String?): String? = text
        ?.replace(secret, MCP_REDACTED_CREDENTIAL)
        ?.replace(java.net.URLEncoder.encode(secret, Charsets.UTF_8.name()), MCP_REDACTED_CREDENTIAL)
    return copy(message = scrub(message) ?: message, detail = scrub(detail))
}
