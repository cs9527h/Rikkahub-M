package me.rerere.rikkahub.data.feedback

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/**
 * 用户端失败的分类。每一类都要能直接展示给用户，不能把 okhttp 的英文异常原样抛到脸上。
 *
 * 分类与 [classifyHttpFailure] / [classifyIoFailure] 一一对应，两个函数都是纯函数，JVM 单测覆盖。
 */
enum class FeedbackErrorKind {
    /** 断网、DNS 解析不出来、连接被拒。 */
    OFFLINE,
    /** 连上了但读写超时。 */
    TIMEOUT,
    /** HTTP 429：10 分钟 5 条 / 1 天 30 条的限流窗口被触发。 */
    RATE_LIMITED,
    /** HTTP 5xx。 */
    SERVER,
    /** 凭证无效，或这条反馈已经被删掉（含凭证作用域下的 404）。 */
    CREDENTIAL_INVALID,
    /** 服务端明确拒绝（400 / 422），提示语用服务端返回的 detail。 */
    REJECTED,
    /** HTTP 413：附件或正文超出服务端上限。 */
    TOO_LARGE,
    /** 返回体不是契约里的形状，解码失败。 */
    MALFORMED,
    /** 其它没归类的失败，例如 404（非凭证作用域）、405。 */
    UNKNOWN,
    ;

    /** 默认展示文案。服务端给了 detail 时，[FeedbackException.message] 会换成 detail。 */
    val userMessage: String
        get() = when (this) {
            OFFLINE -> "网络不可用，检查网络后重试"
            TIMEOUT -> "请求超时，网络可能不稳定"
            RATE_LIMITED -> "提交太频繁了，请稍后再试（10 分钟内最多 5 条，1 天最多 30 条）"
            SERVER -> "服务端出错了，请稍后重试"
            CREDENTIAL_INVALID -> "查询凭证无效，或这条反馈已被删除"
            REJECTED -> "提交内容不符合要求，请检查标题和描述"
            TOO_LARGE -> "内容或附件超过服务端上限，请压缩截图后重试"
            MALFORMED -> "服务端返回的数据无法解析"
            UNKNOWN -> "请求失败，请稍后重试"
        }
}

/**
 * 反馈请求的失败。继承 [IOException]，调用方按异常处理即可，但界面要用 [kind] 和 [message] 分类展示。
 */
class FeedbackException(
    val kind: FeedbackErrorKind,
    override val message: String = kind.userMessage,
    val status: Int? = null,
    val retryAfterSeconds: Long? = null,
    cause: Throwable? = null,
) : IOException(message, cause)

/**
 * 日志只写「操作名 + 分类 + 状态码」。
 *
 * 这里刻意不接受凭证参数：凭证是读取私人内容的唯一凭据，一旦进了 Logcat、崩溃报告或诊断包就等于泄露。
 */
internal object FeedbackLog {
    private const val TAG = "Feedback"

    fun failure(operation: String, error: FeedbackException): String {
        val size = if (error.status != null) " status=${error.status}" else ""
        return "feedback.$operation failed kind=${error.kind}$size"
    }

    fun warn(operation: String, error: FeedbackException) {
        Log.w(TAG, failure(operation, error))
    }
}

private val WireJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private val JsonMediaType = "application/json; charset=utf-8".toMediaType()

@Serializable
private data class NoteRequest(val body: String)

/**
 * 用户端反馈 API 客户端（#695）。
 *
 * 路由与字段全部来自 [FeedbackContract] / docs/FEEDBACK.md，这里不发明字段。
 * 所有方法都在 IO 线程执行，失败抛 [FeedbackException]，不做静默降级：调用方必须能显示真实错误。
 */
class FeedbackClient(
    private val http: OkHttpClient = sharedHttpClient(),
) {
    /** 公告列表，`pinned` 在前，其后按 `updated_at` 倒序；[query] 交给服务端过滤。 */
    suspend fun announcements(query: String = ""): List<FeedbackAnnouncement> {
        val url = if (query.isBlank()) {
            FeedbackApi.ANNOUNCEMENTS
        } else {
            FeedbackApi.ANNOUNCEMENTS.toHttpUrlOrNull()
                ?.newBuilder()
                ?.addQueryParameter("q", query)
                ?.build()
                ?.toString()
                ?: FeedbackApi.ANNOUNCEMENTS
        }
        val request = Request.Builder().url(url).get().build()
        return decodeAnnouncements(execute("announcements", request))
    }

    /** 提交反馈，返回服务端生成的编号与查询凭证。 */
    suspend fun submit(ticket: SubmitTicketRequest): SubmitTicketResponse {
        val body = WireJson.encodeToString(SubmitTicketRequest.serializer(), ticket)
        val request = Request.Builder()
            .url(FeedbackApi.TICKETS)
            .post(body.toRequestBody(JsonMediaType))
            .header("Accept", "application/json")
            .build()
        return decodeSubmit(execute("tickets.submit", request))
    }

    /** 凭凭证查自己的工单：正文、状态、开发者回复、附件元数据。 */
    suspend fun ticket(credential: String): FeedbackTicket {
        val request = Request.Builder()
            .url(FeedbackApi.ticket(credential))
            .get()
            .build()
        return decodeTicket(execute("tickets.get", request, credentialScoped = true))
    }

    /** 追加一条 `author=user` 的补充说明。响应体形状契约未固定，调用方补充完重新拉一次工单。 */
    suspend fun addNote(credential: String, body: String) {
        val payload = WireJson.encodeToString(NoteRequest.serializer(), NoteRequest(body))
        val request = Request.Builder()
            .url(FeedbackApi.ticketNotes(credential))
            .post(payload.toRequestBody(JsonMediaType))
            .header("Accept", "application/json")
            .build()
        execute("tickets.notes", request, credentialScoped = true)
    }

    /** 真删：正文、回复、附件全部删除，服务端不留 tombstone。 */
    suspend fun delete(credential: String) {
        val request = Request.Builder()
            .url(FeedbackApi.ticket(credential))
            .delete()
            .build()
        execute("tickets.delete", request, credentialScoped = true)
    }

    /** 取附件字节。必须带对凭证，服务端不提供公开直链。 */
    suspend fun attachment(credential: String, attachmentId: Long): ByteArray {
        val request = Request.Builder()
            .url(FeedbackApi.attachment(credential, attachmentId))
            .get()
            .build()
        return executeBytes("tickets.attachment", request)
    }

    private suspend fun execute(operation: String, request: Request, credentialScoped: Boolean = false): String =
        withContext(Dispatchers.IO) {
            call(operation, request, credentialScoped) { response ->
                response.body.string()
            }
        }

    private suspend fun executeBytes(operation: String, request: Request): ByteArray =
        withContext(Dispatchers.IO) {
            call(operation, request, credentialScoped = true) { response ->
                response.body.bytes()
            }
        }

    private inline fun <T> call(
        operation: String,
        request: Request,
        credentialScoped: Boolean,
        read: (okhttp3.Response) -> T,
    ): T {
        val failure: FeedbackException
        try {
            http.newCall(request).execute().use { response ->
                if (response.isSuccessful) return read(response)
                failure = classifyHttpFailure(
                    code = response.code,
                    retryAfterSeconds = response.header("Retry-After")?.toLongOrNull(),
                    detail = errorDetail(response.body.string()),
                    credentialScoped = credentialScoped,
                )
            }
        } catch (error: FeedbackException) {
            throw error
        } catch (error: IOException) {
            throw classifyIoFailure(error).also { FeedbackLog.warn(operation, it) }
        }
        // withContext 之外不抛出：先在这里统一记日志再抛，避免在 use{} 里抛被 okhttp 吞掉
        FeedbackLog.warn(operation, failure)
        throw failure
    }

    companion object {
        // 反馈是低频人工操作：连接慢一点可以等，但读写超时之后要给用户明确的「超时」而不是一直转圈。
        private const val CONNECT_TIMEOUT_SECONDS = 15L
        private const val READ_TIMEOUT_SECONDS = 30L
        private const val WRITE_TIMEOUT_SECONDS = 60L

        private var client: OkHttpClient? = null

        fun sharedHttpClient(): OkHttpClient = client ?: synchronized(this) {
            client ?: OkHttpClient.Builder()
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .build()
                .also { client = it }
        }
    }
}

/** HTTP 失败分类。纯函数，单测直接覆盖边界值。 */
internal fun classifyHttpFailure(
    code: Int,
    retryAfterSeconds: Long? = null,
    detail: String? = null,
    credentialScoped: Boolean = false,
): FeedbackException {
    val kind = when {
        code == 401 || code == 403 -> FeedbackErrorKind.CREDENTIAL_INVALID
        code == 404 && credentialScoped -> FeedbackErrorKind.CREDENTIAL_INVALID
        code == 408 -> FeedbackErrorKind.TIMEOUT
        code == 413 -> FeedbackErrorKind.TOO_LARGE
        code == 429 -> FeedbackErrorKind.RATE_LIMITED
        code == 400 || code == 422 -> FeedbackErrorKind.REJECTED
        code in 500..599 -> FeedbackErrorKind.SERVER
        else -> FeedbackErrorKind.UNKNOWN
    }
    return FeedbackException(
        kind = kind,
        message = httpMessage(kind, code, retryAfterSeconds, detail),
        status = code,
        retryAfterSeconds = retryAfterSeconds,
    )
}

/** 网络层失败分类：超时、断网、TLS 失败各自有话说，不做「加载失败」这种糊涂提示。 */
internal fun classifyIoFailure(error: IOException): FeedbackException {
    val isTimeout = error is SocketTimeoutException ||
        error is InterruptedIOException && error.message?.contains("timeout", ignoreCase = true) == true
    val isOffline = error is UnknownHostException || error is ConnectException || error is SSLException
    val kind = when {
        isTimeout -> FeedbackErrorKind.TIMEOUT
        isOffline -> FeedbackErrorKind.OFFLINE
        else -> FeedbackErrorKind.UNKNOWN
    }
    return FeedbackException(kind = kind, message = kind.userMessage, cause = error)
}

private fun httpMessage(
    kind: FeedbackErrorKind,
    code: Int,
    retryAfterSeconds: Long?,
    detail: String?,
): String = when (kind) {
    FeedbackErrorKind.REJECTED -> detail?.takeIf { it.isNotBlank() } ?: kind.userMessage
    FeedbackErrorKind.RATE_LIMITED -> retryAfterSeconds
        ?.takeIf { it > 0 }
        ?.let { "提交太频繁了，请 ${it} 秒后再试" }
        ?: kind.userMessage
    FeedbackErrorKind.TOO_LARGE -> detail?.takeIf { it.isNotBlank() } ?: kind.userMessage
    FeedbackErrorKind.SERVER -> "服务端出错了（HTTP $code），请稍后重试"
    FeedbackErrorKind.UNKNOWN -> "请求失败（HTTP $code）"
    else -> kind.userMessage
}

/** 从服务端错误体里取出人能看懂的那一句。取不到就返回 null，交给分类的默认文案。 */
internal fun errorDetail(body: String): String? {
    val trimmed = body.trim()
    if (trimmed.isEmpty()) return null
    val parsed = runCatching {
        val obj = WireJson.parseToJsonElement(trimmed).jsonObject
        detailText(obj["detail"]) ?: detailText(obj["error"])
    }.getOrNull()
    return parsed?.takeIf { it.isNotBlank() } ?: trimmed.take(200)
}

private fun detailText(element: JsonElement?): String? = when (element) {
    is JsonPrimitive -> element.contentOrNull?.takeIf { it.isNotBlank() }
    is JsonArray -> element.mapNotNull { item ->
        when (item) {
            is JsonPrimitive -> item.contentOrNull
            is JsonObject -> (item["msg"] as? JsonPrimitive)?.contentOrNull
            else -> null
        }
    }.filter { it.isNotBlank() }.joinToString("；").takeIf { it.isNotBlank() }
    else -> null
}

/** 公告列表。兼容 `{"items": [...]}` 与直接的 `[...]` 两种返回体，字段缺失走 [FeedbackAnnouncement] 的默认值。 */
internal fun decodeAnnouncements(body: String): List<FeedbackAnnouncement> =
    runCatching {
        val element = WireJson.parseToJsonElement(body)
        val items = when (element) {
            is JsonArray -> element
            is JsonObject -> element["items"] as? JsonArray ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        items.map { WireJson.decodeFromJsonElement(FeedbackAnnouncement.serializer(), it) }
    }.getOrElse { throw FeedbackException(FeedbackErrorKind.MALFORMED, cause = it) }

internal fun decodeTicket(body: String): FeedbackTicket =
    runCatching { WireJson.decodeFromString(FeedbackTicket.serializer(), body) }
        .getOrElse { throw FeedbackException(FeedbackErrorKind.MALFORMED, cause = it) }

internal fun decodeSubmit(body: String): SubmitTicketResponse =
    runCatching { WireJson.decodeFromString(SubmitTicketResponse.serializer(), body) }
        .getOrElse { throw FeedbackException(FeedbackErrorKind.MALFORMED, cause = it) }

/** 置顶优先，其余按更新时间倒序。服务端已经排过，本地再排一次，列表不会因为缓存顺序跳。 */
internal fun sortAnnouncements(items: List<FeedbackAnnouncement>): List<FeedbackAnnouncement> =
    items.sortedWith(
        compareByDescending<FeedbackAnnouncement> { it.pinned }.thenByDescending { it.updatedAt }
    )

/** 本地过滤：标题或正文命中即保留，忽略大小写。 */
internal fun filterAnnouncements(items: List<FeedbackAnnouncement>, query: String): List<FeedbackAnnouncement> {
    val keyword = query.trim()
    if (keyword.isEmpty()) return items
    return items.filter {
        it.title.contains(keyword, ignoreCase = true) || it.body.contains(keyword, ignoreCase = true)
    }
}

/**
 * 服务端时间戳是 ISO 8601（`2026-01-02T03:04:05Z`）。只截到分钟展示，不引时间库：
 * 列表里需要的是「哪天的反馈」，时区换算交给用户读数字。
 */
internal fun displayTimestamp(raw: String): String {
    val value = raw.trim()
    if (value.isEmpty()) return ""
    val date = value.substringBefore('T')
    val time = value.substringAfter('T', "").take(5)
    return if (time.length == 5) "$date $time" else date
}
