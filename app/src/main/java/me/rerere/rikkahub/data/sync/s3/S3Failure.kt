package me.rerere.rikkahub.data.sync.s3

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * RM-047 S3 侧：失败分类。
 *
 * S3 的错误语义和 WebDAV 不完全一样：限流在 S3 里通常表现为 503 `SlowDown` 或 429，
 * 桶空间/配额问题常见 507；鉴权与签名错误是 403。这里只区分「重试有意义」和
 * 「重试没有意义」，具体文案交给调用方。
 */
internal enum class S3Failure(val transient: Boolean) {
    NETWORK(true),
    TIMEOUT(true),
    RATE_LIMIT(true),
    SERVER(true),
    AUTH(false),
    NOT_FOUND(false),
    CONFLICT(false),
    QUOTA(false),
    UNKNOWN(false),
}

internal fun s3FailureOfStatus(status: Int): S3Failure = when {
    status == 401 || status == 403 -> S3Failure.AUTH
    status == 404 -> S3Failure.NOT_FOUND
    status == 408 -> S3Failure.TIMEOUT
    status == 409 -> S3Failure.CONFLICT
    status == 429 -> S3Failure.RATE_LIMIT
    status == 507 -> S3Failure.QUOTA
    status in 500..599 -> S3Failure.SERVER
    else -> S3Failure.UNKNOWN
}

/**
 * 和 WebDAV 一样先看完整条 cause 链：Ktor 把真实原因包在 cause 里，
 * 泛化的 IOException 只作兜底，更具体的超时/鉴权优先。
 */
internal fun s3FailureOf(error: Throwable): S3Failure {
    var cursor: Throwable? = error
    var depth = 0
    var fallback: S3Failure? = null
    while (cursor != null && depth < MAX_CAUSE_DEPTH) {
        when (cursor) {
            is S3Exception -> cursor.statusCode?.let { return s3FailureOfStatus(it) }
            is SocketTimeoutException -> return S3Failure.TIMEOUT
            is UnknownHostException, is ConnectException, is SSLException -> return S3Failure.NETWORK
            is IOException -> if (fallback == null) fallback = S3Failure.NETWORK
            else -> Unit
        }
        cursor = cursor.cause
        depth += 1
    }
    return fallback ?: S3Failure.UNKNOWN
}

private const val MAX_CAUSE_DEPTH = 8
