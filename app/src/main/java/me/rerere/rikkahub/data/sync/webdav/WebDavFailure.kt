package me.rerere.rikkahub.data.sync.webdav

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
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
 * 只重试 transient 失败。
 *
 * 参与重试的请求（PUT/GET/HEAD/DELETE/MKCOL/PROPFIND）在 HTTP 语义里都幂等，重发不会
 * 多写一份数据；流式下载由调用方负责在每次重试前清掉半截文件。
 *
 * [sleeper] 可注入，测试里不真的睡。
 */
internal class WebDavRetry(
    private val maxAttempts: Int = 3,
    private val initialDelayMillis: Long = 400,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
) {
    init {
        require(maxAttempts >= 1) { "maxAttempts 至少为 1：$maxAttempts" }
        require(initialDelayMillis >= 0) { "initialDelayMillis 不能为负：$initialDelayMillis" }
    }

    suspend fun <T> run(block: suspend (attempt: Int) -> T): T {
        var attempt = 1
        while (true) {
            try {
                return block(attempt)
            } catch (e: CancellationException) {
                // 用户取消备份不是网络故障，必须原样抛出去
                throw e
            } catch (e: Throwable) {
                val failure = webDavFailureOf(e)
                if (attempt >= maxAttempts || !failure.transient) throw e
                sleeper(initialDelayMillis shl (attempt - 1))
                attempt += 1
            }
        }
    }
}
