package me.rerere.ai.util

import okhttp3.Response
import java.io.IOException
import kotlin.time.Duration

/**
 * 带 HTTP 状态码的网络失败。
 *
 * 仍然是 [IOException]，所以"网络故障"这层判断照旧成立；额外带着状态码和 `Retry-After`，
 * 让重试策略能区分 429（该等一会儿再试）和 401（再试一百次也没用）。
 */
class HttpFailureException(
    cause: Throwable,
    val statusCode: Int,
    val retryAfter: Duration? = null,
) : IOException(cause.message ?: "HTTP $statusCode", cause)

/** 值得重试的状态码：超时、限流、服务端故障。其它 4xx 属于请求本身有问题。 */
fun isRetryableHttpStatus(statusCode: Int): Boolean =
    statusCode == 408 || statusCode == 429 || statusCode in 500..599

/** 沿 cause 链找 HTTP 状态码；包装过几层的错误也能认出来。app 层也用它给重试提示分类，故为 public */
fun Throwable.httpStatus(): Int? {
    var cursor: Throwable? = this
    var depth = 0
    while (cursor != null && depth < MAX_CHAIN_DEPTH) {
        when (cursor) {
            is HttpFailureException -> return cursor.statusCode
            is HttpException -> cursor.statusCode?.let { return it }
        }
        cursor = cursor.cause
        depth++
    }
    return null
}

/**
 * 沿 cause 链判断是否存在被显式标记为「不可重试」的 [HttpException]。
 *
 * [HttpException.retryable] 为 false 表示账号没开通/额度为 0 这类再试也不会好的错误；
 * 即便它带 429/5xx 状态码，重试策略也必须直接放弃，不能按通用状态码规则重新拉起。
 */
internal fun Throwable.retryableAllowed(): Boolean {
    var cursor: Throwable? = this
    var depth = 0
    while (cursor != null && depth < MAX_CHAIN_DEPTH) {
        if (cursor is HttpException && !cursor.retryable) return false
        cursor = cursor.cause
        depth++
    }
    return true
}

/** 沿 cause 链找服务端给出的 `Retry-After` */
internal fun Throwable.retryAfterHint(): Duration? {
    var cursor: Throwable? = this
    var depth = 0
    while (cursor != null && depth < MAX_CHAIN_DEPTH) {
        val hint = when (cursor) {
            is HttpFailureException -> cursor.retryAfter
            is HttpException -> cursor.retryAfter
            else -> null
        }
        if (hint != null) return hint
        cursor = cursor.cause
        depth++
    }
    return null
}

/**
 * 把响应里的状态码和 `Retry-After` 挂到失败上。
 *
 * 只有 4xx/5xx 才挂：正常结束（200）时的断流就是纯网络问题，不需要状态码。
 */
internal fun Throwable.withHttpHint(response: Response?): Throwable {
    val code = response?.code ?: return this
    if (code < 400) return this
    val hint = RetryAfter.parse(response.header("Retry-After"))
    return when (this) {
        // 已经是结构化错误：补齐状态码即可，消息体保持原样
        is HttpException -> HttpException(
            message ?: "HTTP $code",
            code,
            retryAfter ?: hint,
            retryable = retryable,
        )
        is HttpFailureException -> this
        else -> HttpFailureException(this, code, hint)
    }
}

private const val MAX_CHAIN_DEPTH = 8
