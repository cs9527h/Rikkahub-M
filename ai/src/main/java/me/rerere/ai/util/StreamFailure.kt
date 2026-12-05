package me.rerere.ai.util

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Response
import java.io.IOException

/** Malformed/empty error bodies must never turn an SSE failure into successful completion. */
internal fun streamFailure(
    operation: String,
    error: Throwable?,
    response: Response?,
    decode: (String) -> Throwable = {
        // Lenient JSON can parse an arbitrary error page as a primitive. It is not the provider's
        // structured error contract; retain the HTTP status rather than displaying its raw body.
        val detail = json.parseToJsonElement(it)
        require(detail is JsonObject) { "Expected a structured provider error" }
        detail.parseErrorDetail()
    },
): Throwable {
    if (error is CancellationException) return error
    var failure = error ?: IOException("$operation failed (HTTP ${response?.code ?: "unknown"})")
    try {
        // RealEventSource owns the Response; peek keeps that ownership and bounds diagnostics parsing.
        val body = response?.peekBody(16 * 1024)?.string()
        if (!body.isNullOrBlank()) {
            // 额度 0/0 的 429 不是"稍后重试就好"，而是账号没开通这条通道：必须先于通用解析判掉。
            // 这个判断本来就接在非流式路径与 Responses 的流式路径上，但 Chat Completions / Claude /
            // Google 的流式请求走的是这里，漏判的结果是白等三次退避（RM-027 的规则）。
            // 返回的异常仍然不带状态码：带 429 会被"429 就该重试"的通用规则重新判成可重试。
            rateLimitEntitlementException(response?.code ?: 0, body)?.let { entitlement ->
                return entitlement.apply { addSuppressed(failure) }
            }
            val detail = decode(body)
            if (error == null) failure = detail else failure.addSuppressed(detail)
        }
    } catch (parseError: Exception) {
        if (parseError is CancellationException) return parseError
        failure.addSuppressed(parseError)
    }
    // 4xx/5xx 才挂状态码：重试策略靠它区分"限流等一会儿"和"鉴权失败别重试"
    return failure.withHttpHint(response)
}

/**
 * 非流式请求收到非 2xx 响应时，复用流式同一套错误分类（状态码、结构化错误体、0/0 额度判定），
 * 并关闭响应体。
 *
 * 此前非流式路径只抛一个把状态码拼进文本的普通 [Exception]：[Throwable.httpStatus] 读不到，
 * 重试策略既不会把 5xx/429 当网络故障重试，也无法在 4xx 之间区分鉴权失败与模型不存在。
 */
internal fun httpResponseFailure(operation: String, response: Response): Throwable {
    val status = response.code
    val failure = streamFailure(operation, null, response) { body ->
        // 非流式路径只保留状态码与结构化错误里的机读 code：
        // 供应商的 message 是自由文本，既可能夹带用户内容（隐私红线），
        // 又会让「模型不存在」这类判断只能靠模糊匹配整段文本。
        val code = providerErrorCode(body)
        if (code == null) {
            HttpException("$operation failed (HTTP $status)")
        } else {
            HttpException("$operation failed (HTTP $status, code=$code)")
        }
    }
    response.close()
    return failure
}

/** 结构化错误体里的机读 code：只看 `error.code` / `code` / `type`，且只接受短标识符。 */
internal fun providerErrorCode(body: String): String? = runCatching {
    val obj = json.parseToJsonElement(body) as? JsonObject ?: return null
    val scopes = buildList {
        (obj["error"] as? JsonObject)?.let { add(it) }
        add(obj)
    }
    scopes.firstNotNullOfOrNull { scope ->
        listOf("code", "type")
            .firstNotNullOfOrNull { key ->
                (scope[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
            }
    }?.takeIf { value -> value.length in 2..40 && value.all { it.isLetterOrDigit() || it in "_-." } }
}.getOrNull()
