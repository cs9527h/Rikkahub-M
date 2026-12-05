package me.rerere.rikkahub.data.ai.mcp

sealed class McpStatus {
    data object Idle : McpStatus()
    data object Connecting : McpStatus()
    data object Connected : McpStatus()
    data class Reconnecting(val attempt: Int, val maxAttempts: Int) : McpStatus()

    /**
     * 连接/同步出错。
     *
     * @param message 简短摘要，用于列表内联展示
     * @param detail 完整错误信息（含 cause 链与堆栈），用于展开查看与复制；无异常来源时为 null
     */
    data class Error(val message: String, val detail: String? = null) : McpStatus() {
        companion object {
            fun from(throwable: Throwable, fallbackMessage: String? = null): Error {
                val summary = throwable.message?.takeIf { it.isNotBlank() }
                    ?: fallbackMessage
                    ?: throwable.javaClass.simpleName
                return Error(message = summary, detail = throwable.stackTraceToString())
            }
        }
    }

    /** 服务器返回 401，需要用户完成 OAuth 授权。 */
    data object NeedsAuthorization : McpStatus()

    /** 正在进行 OAuth 授权流程（等待浏览器回调 / 交换令牌）。 */
    data object Authorizing : McpStatus()

    /**
     * 配置还不完整，连接根本没开始（缺地址、缺凭据、地址非法）。
     *
     * 这是正常中间状态，不是故障：界面用中性色 + 明确的下一步入口，而不是错误红。
     */
    data class NotConfigured(val issue: McpConfigIssue) : McpStatus()

    val isConnected: Boolean
        get() = this == Connected
}

/** 配置不完整的具体原因，用于展示对应入口（填凭据 / 改地址）。 */
enum class McpConfigIssue {
    MISSING_URL,
    MISSING_CREDENTIAL,
    INVALID_URL,
    UNSUPPORTED_RUNTIME,
    COVERED_BY_NATIVE,
}

/** 错误文本里被抹掉的凭据占位符。 */
internal const val MCP_REDACTED_CREDENTIAL = "***"

/**
 * 把错误文本里出现的预制凭据抹掉。
 *
 * Exa / Tavily / Firecrawl 的 Key 按官方约定放在 query 或路径里，异常消息（以及用户能复制的
 * 详情）常常整段带上请求 URL；直接展示或复制就等于把凭据写进日志和剪贴板。
 */
internal fun McpStatus.Error.redactedFor(config: McpServerConfig): McpStatus.Error {
    val secret = config.commonOptions.presetAuth?.credential?.takeIf { it.isNotBlank() }
        ?: return this

    fun scrub(text: String?): String? = text
        ?.replace(secret, MCP_REDACTED_CREDENTIAL)
        ?.replace(java.net.URLEncoder.encode(secret, Charsets.UTF_8.name()), MCP_REDACTED_CREDENTIAL)

    return copy(message = scrub(message) ?: message, detail = scrub(detail))
}
