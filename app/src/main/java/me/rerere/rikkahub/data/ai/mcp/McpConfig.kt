package me.rerere.rikkahub.data.ai.mcp

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import me.rerere.ai.core.InputSchema
import kotlin.uuid.Uuid

@Serializable
data class McpCommonOptions(
    val enable: Boolean = true,
    val name: String = "",
    val headers: List<Pair<String, String>> = emptyList(),
    val tools: List<McpTool> = emptyList(),
    val oauth: McpOAuthState? = null,
    /**
     * 预制扩展声明的认证方式与用户填写的凭据。
     *
     * 凭据单独存这里，不拼进 [headers]/[url]，这样界面可以区分“用户自己写的请求头”和
     * “预制项要求的凭据”，升级时也只迁移后者。为 null 表示用户自建或 2.1.0 之前的旧配置。
     */
    val presetAuth: McpPresetAuth? = null,
)

/** 预制 MCP 的认证方式落地形态。 */
@Serializable
data class McpPresetAuth(
    val presetId: String = "",
    /** none / api_key / pat / oauth */
    val mode: String = MODE_NONE,
    /** 用户填写的令牌或 API Key；只在请求时注入，toString 脱敏。 */
    val credential: String? = null,
    /** 注入为请求头时使用；例如 Authorization + "Bearer "。 */
    val headerName: String? = null,
    val headerPrefix: String = "",
    /** 注入为查询参数时使用；例如 exaApiKey / tavilyApiKey。 */
    val queryParam: String? = null,
    /** 注入为 URL 路径时使用；`{key}` 会被替换成凭据。 */
    val urlTemplate: String? = null,
    /** 凭据是否必需；Firecrawl 这类有 keyless 额度的服务为 false。 */
    val credentialRequired: Boolean = true,
) {
    val needsCredential: Boolean
        get() = credentialRequired && (mode == MODE_API_KEY || mode == MODE_PAT)

    val hasCredential: Boolean
        get() = !credential.isNullOrBlank()

    /** 只有 OAuth 预制项才允许把 401 当成“去授权”，其余 401 是凭据错误。 */
    val allowsOAuth: Boolean
        get() = mode == MODE_OAUTH

    override fun toString(): String =
        "McpPresetAuth(presetId=$presetId, mode=$mode, credential=${credential.masked()}, " +
            "headerName=$headerName, headerPrefix=$headerPrefix, queryParam=$queryParam, " +
            "urlTemplate=$urlTemplate)"

    private fun String?.masked(): String = when {
        this == null -> "null"
        isBlank() -> "***"
        else -> "***($length)"
    }

    companion object {
        const val MODE_NONE = "none"
        const val MODE_API_KEY = "api_key"
        const val MODE_PAT = "pat"
        const val MODE_OAUTH = "oauth"
    }
}

/**
 * OAuth 2.1 授权状态，遵循 MCP 授权规范 (2025-11-25)。
 *
 * 持久化了动态客户端注册结果、授权服务器端点以及令牌，用于对需要
 * OAuth 授权的 MCP Server 注入 `Authorization: Bearer` 请求头并支持刷新。
 */
@Serializable
data class McpOAuthState(
    val enabled: Boolean = false,
    val clientId: String? = null,
    val clientSecret: String? = null,
    val authorizationEndpoint: String? = null,
    val tokenEndpoint: String? = null,
    val registrationEndpoint: String? = null,
    val redirectUri: String? = null,
    val scope: String? = null,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val expiresAt: Long = 0L, // epoch millis, 0 表示未知/不过期
) {
    val isAuthorized: Boolean get() = !accessToken.isNullOrBlank()

    // 脱敏 toString，避免 client_secret / token 随 config 打印到日志
    override fun toString(): String =
        "McpOAuthState(enabled=$enabled, clientId=$clientId, clientSecret=${clientSecret.masked()}, " +
            "authorizationEndpoint=$authorizationEndpoint, tokenEndpoint=$tokenEndpoint, " +
            "registrationEndpoint=$registrationEndpoint, redirectUri=$redirectUri, scope=$scope, " +
            "accessToken=${accessToken.masked()}, refreshToken=${refreshToken.masked()}, expiresAt=$expiresAt)"

    private fun String?.masked(): String = when {
        this == null -> "null"
        isBlank() -> "***"
        else -> "***($length)"
    }
}

@Serializable
data class McpTool(
    val enable: Boolean = true,
    val name: String = "",
    val description: String? = null,
    val inputSchema: InputSchema? = null,
    val needsApproval: Boolean = false
)

@Serializable
sealed class McpServerConfig {
    abstract val id: Uuid
    abstract val commonOptions: McpCommonOptions

    abstract fun clone(
        id: Uuid = this.id,
        commonOptions: McpCommonOptions = this.commonOptions
    ): McpServerConfig

    @Serializable
    @SerialName("sse")
    data class SseTransportServer(
        override val id: Uuid = Uuid.random(),
        override val commonOptions: McpCommonOptions = McpCommonOptions(),
        val url: String = "",
    ) : McpServerConfig() {
        override fun clone(id: Uuid, commonOptions: McpCommonOptions): McpServerConfig {
            return copy(id = id, commonOptions = commonOptions)
        }
    }

    @Serializable
    @SerialName("streamable_http")
    data class StreamableHTTPServer(
        override val id: Uuid = Uuid.random(),
        override val commonOptions: McpCommonOptions = McpCommonOptions(),
        val url: String = "",
    ) : McpServerConfig() {
        override fun clone(id: Uuid, commonOptions: McpCommonOptions): McpServerConfig {
            return copy(id = id, commonOptions = commonOptions)
        }
    }
}

/** MCP Server 的配置地址（作为 OAuth 的 canonical resource 标识，不含凭据）。 */
val McpServerConfig.serverUrl: String
    get() = when (this) {
        is McpServerConfig.SseTransportServer -> url
        is McpServerConfig.StreamableHTTPServer -> url
    }

/**
 * 实际请求地址。
 *
 * 部分官方 MCP（Exa / Tavily / Firecrawl）按规范把 API Key 放在 query 或路径里，
 * 而不是 Authorization 头；这里统一由预制凭据生成，避免用户手动改地址。
 */
val McpServerConfig.resolvedUrl: String
    get() {
        val auth = commonOptions.presetAuth ?: return serverUrl
        val credential = auth.credential?.takeIf { it.isNotBlank() } ?: return serverUrl
        auth.urlTemplate?.takeIf { it.isNotBlank() }?.let { template ->
            return template.replace(URL_TEMPLATE_PLACEHOLDER, encode(credential))
        }
        val param = auth.queryParam?.takeIf { it.isNotBlank() } ?: return serverUrl
        val separator = if (serverUrl.contains('?')) '&' else '?'
        return serverUrl + separator + param + "=" + encode(credential)
    }

/** 预制凭据尚未填写：不连接、不注入工具，界面显示“待配置”。 */
val McpServerConfig.missingCredential: Boolean
    get() = commonOptions.presetAuth?.let { it.needsCredential && !it.hasCredential } == true

/**
 * 实际请求头：用户手写头优先，其次预制凭据头，最后 OAuth Bearer。
 * 同一名字只出现一次，避免 OkHttp 收到重复 Authorization。
 */
internal fun McpServerConfig.resolvedRequestHeaders(): List<Pair<String, String>> {
    // 设置页“添加请求头”后未填写会留下空名称，OkHttp 会直接抛出 "name is empty"
    val base = commonOptions.headers.filter { it.first.isNotBlank() }
    val withPreset = commonOptions.presetAuth
        ?.takeIf { it.hasCredential && !it.headerName.isNullOrBlank() }
        ?.let { auth ->
            val name = auth.headerName!!
            if (base.any { it.first.equals(name, ignoreCase = true) }) {
                base
            } else {
                base + (name to auth.headerPrefix + auth.credential!!)
            }
        }
        ?: base
    val token = commonOptions.oauth?.takeIf { it.enabled }?.accessToken
    val hasAuthorization = withPreset.any { it.first.equals("Authorization", ignoreCase = true) }
    return if (!token.isNullOrBlank() && !hasAuthorization) {
        withPreset + ("Authorization" to "Bearer $token")
    } else {
        withPreset
    }
}

internal const val URL_TEMPLATE_PLACEHOLDER = "{key}"

private fun encode(value: String): String =
    java.net.URLEncoder.encode(value, Charsets.UTF_8.name())
