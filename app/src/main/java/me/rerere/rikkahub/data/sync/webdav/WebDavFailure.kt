package me.rerere.rikkahub.data.sync.webdav

import kotlinx.coroutines.delay
import me.rerere.rikkahub.data.sync.TransientRetry
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * RM-047：WebDAV 失败的统一语义。
 *
 * 以前 `WebDavClient` 里每个方法都只发一次请求，失败就直接把 `WebDavException` 抛给界面：
 * 地铁里断一下网、服务端一次 502、限流一次 429，整个备份就废了；反过来 401/403 这种
 * 重试一万次也不会成功的错误，也没有明确边界。
 *
 * 这里把 HTTP 状态和 IO 异常链映射成同一套分类，只有 [transient] 为真的才重试。
 */
internal enum class WebDavFailure(val transient: Boolean) {
    /** DNS 失败、连接被拒、TLS 握手失败、连接中断 */
    NETWORK(true),

    /** 408 或 SocketTimeoutException：服务端/链路太慢，值得再来一次 */
    TIMEOUT(true),

    /** 429：被限流，退避后重试 */
    RATE_LIMIT(true),

    /** 5xx：服务端临时故障 */
    SERVER(true),

    /** 401/403：账号密码或权限问题，重试没有意义 */
    AUTH(false),

    /** 404：路径不存在 */
    NOT_FOUND(false),

    /** 409：目标被并发创建/冲突 */
    CONFLICT(false),

    /** 423：资源被 WebDAV 锁住 */
    LOCKED(false),

    /** 507：服务端空间不足，重试只会继续失败 */
    QUOTA(false),

    /** 本地磁盘/写入失败：不是远端鉴权或配额问题，重试没有意义，需要提示用户检查存储。 */
    LOCAL_WRITE(false),

    UNKNOWN(false),
}

internal fun webDavFailureOfStatus(status: Int): WebDavFailure = when {
    status == 401 || status == 403 -> WebDavFailure.AUTH
    status == 404 -> WebDavFailure.NOT_FOUND
    status == 408 -> WebDavFailure.TIMEOUT
    status == 409 -> WebDavFailure.CONFLICT
    status == 423 -> WebDavFailure.LOCKED
    status == 429 -> WebDavFailure.RATE_LIMIT
    status == 507 -> WebDavFailure.QUOTA
    status in 500..599 -> WebDavFailure.SERVER
    else -> WebDavFailure.UNKNOWN
}

/**
 * 按异常链分类。Ktor/OkHttp 常把真实原因包在 cause 里，所以往下找几层；
 * 中途遇到 [WebDavException] 直接按它的状态码判断，不再看更外层。
 */
internal fun webDavFailureOf(error: Throwable): WebDavFailure {
    var cursor: Throwable? = error
    var depth = 0
    // 泛化的 IOException 只作为兜底：`IOException("wrapper", SocketTimeoutException)` 要判成超时，
    // `IOException("wrapped", WebDavException(401))` 要判成鉴权失败，所以先把整条 cause 链看完，
    // 找到更具体的类型就以它为准。
    var fallback: WebDavFailure? = null
    while (cursor != null && depth < MAX_CAUSE_DEPTH) {
        when (cursor) {
            is WebDavException -> return webDavFailureOfStatus(cursor.statusCode)
            is WebDavLocalDownloadException -> return WebDavFailure.LOCAL_WRITE
            is SocketTimeoutException -> return WebDavFailure.TIMEOUT
            is UnknownHostException, is ConnectException, is SSLException -> return WebDavFailure.NETWORK
            is IOException -> if (fallback == null) fallback = WebDavFailure.NETWORK
            else -> Unit
        }
        cursor = cursor.cause
        depth += 1
    }
    return fallback ?: WebDavFailure.UNKNOWN
}

private const val MAX_CAUSE_DEPTH = 8

/**
 * WebDAV 侧的重试入口：判定规则在 [webDavFailureOf]，循环本身和 S3 共用 [TransientRetry]。
 */
internal class WebDavRetry(
    maxAttempts: Int = 3,
    initialDelayMillis: Long = 400,
    sleeper: suspend (Long) -> Unit = { delay(it) },
) {
    private val inner = TransientRetry(
        maxAttempts = maxAttempts,
        initialDelayMillis = initialDelayMillis,
        isTransient = { webDavFailureOf(it).transient },
        sleeper = sleeper,
    )

    suspend fun <T> run(block: suspend (attempt: Int) -> T): T = inner.run(block)
}
