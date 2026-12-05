package me.rerere.rikkahub.ui.pages.setting.components

import kotlinx.serialization.SerializationException
import me.rerere.ai.util.HttpException
import me.rerere.ai.util.httpStatus
import java.io.IOException
import java.net.ProtocolException

internal enum class ConnectionFailureKind {
    Network,
    Authentication,
    Model,
    Protocol,
    RateLimit,
    Server,
    Unknown,
}

/** Only these values may cross from provider failures to localized UI text. */
internal data class ConnectionFailure(val kind: ConnectionFailureKind, val status: Int? = null)

internal class EmptyConnectionProbeReply : IllegalStateException()

internal fun classifyConnectionFailure(error: Throwable): ConnectionFailure {
    val chain = generateSequence(error) { it.cause }.take(8).toList()
    val status = error.httpStatus()?.takeIf { it in 400..599 }
        ?: chain.firstNotNullOfOrNull {
            // Several non-stream adapters still wrap HTTP errors in this exact, local envelope.
            LEGACY_STATUS.find(it.message.orEmpty().take(40))?.groupValues?.get(1)?.toIntOrNull()
        }
    val kind = when {
        status == 401 || status == 403 -> ConnectionFailureKind.Authentication
        status == 429 || chain.any { it is HttpException && !it.retryable && it.statusCode == null } ->
            ConnectionFailureKind.RateLimit
        status != null && status >= 500 -> ConnectionFailureKind.Server
        status == 408 -> ConnectionFailureKind.Network
        chain.any {
            MODEL_FAILURE.containsMatchIn(it.message.orEmpty().take(1024)) ||
                // 结构化错误体把分类码单独放在 code/type/status 里，消息里可能根本没有
                // 「model not found」字样；只靠正则会把「模型不存在」误判成端点/协议错误。
                (it as? HttpException)?.providerErrorCode?.let { code ->
                    MODEL_FAILURE.containsMatchIn(code)
                } == true
        } -> ConnectionFailureKind.Model
        status != null -> ConnectionFailureKind.Protocol
        chain.any {
            it is EmptyConnectionProbeReply || it is SerializationException || it is ProtocolException ||
                RESPONSE_FORMAT_FAILURE.containsMatchIn(it.message.orEmpty().take(200))
        } -> ConnectionFailureKind.Protocol
        chain.any { it is IOException } -> ConnectionFailureKind.Network
        else -> ConnectionFailureKind.Unknown
    }
    return ConnectionFailure(kind, status)
}

private val LEGACY_STATUS = Regex("""^Failed to get response: ([45][0-9]{2})(?=\s|$)""")
private val MODEL_FAILURE = Regex(
    """\b(?:model_not_found|invalid_model|unsupported_model|model_not_supported|deploymentnotfound)\b|""" +
        """\bmodel(?:s/[\w./:-]+|\s+(?:['"`][^'"`\r\n]{1,128}['"`]|[\w./:-]+))?\s+""" +
        """(?:(?:is\s+)?(?:not found|not supported)|does not exist|was not found)\b""",
    RegexOption.IGNORE_CASE,
)
private val RESPONSE_FORMAT_FAILURE = Regex(
    """^choices 缺失或为空:|^message is null$|^No candidates in response$|^Expected (?:URL scheme|JsonObject|JsonArray)""",
    RegexOption.IGNORE_CASE,
)
