package me.rerere.rikkahub.data.feedback

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/**
 * 用户端的失败分类。每一类都要能直接展示给用户，不能把 okhttp 的英文异常原样抛到脸上。
 *
 * 分类函数 [classifyHttpFailure] / [classifyIoFailure] 都是纯函数，JVM 单测逐条覆盖。
 */
enum class FeedbackErrorKind {
    /** 断网、DNS 解析不出来、连接被拒、TLS 失败。 */
    OFFLINE,
    /** 连上了但读写超时。 */
    TIMEOUT,
    /** HTTP 429：提交每小时 6 条 / 查询每小时 60 次的内存窗口被触发。 */
    RATE_LIMITED,
    /** HTTP 5xx。 */
    SERVER,
    /** 凭证无效，或这条反馈已被删除（服务端对越权与不存在统一 403/404）。 */
    CREDENTIAL_INVALID,
    /** 服务端明确拒绝（400 / 413 / 422），提示语优先用服务端返回的 detail。 */
    REJECTED,
    /** 返回体不是契约里的形状，解码失败。 */
    MALFORMED,
    /** 其它没归类的失败。 */
    UNKNOWN,
    ;

    /** 默认展示文案。服务端给了 detail 时，[FeedbackException.message] 会换成 detail。 */
    val userMessage: String
        get() = when (this) {
            OFFLINE -> "网络不可用，检查网络后重试"
            TIMEOUT -> "请求超时，网络可能不稳定"
            RATE_LIMITED -> "操作太频繁了，请稍后再试"
            SERVER -> "服务端出错了，请稍后重试"
            CREDENTIAL_INVALID -> "查询凭证无效，或这条反馈已被删除"
            REJECTED -> "提交内容不符合要求，请检查正文与附件"
            MALFORMED -> "服务端返回的数据无法解析"
            UNKNOWN -> "请求失败，请稍后重试"
        }
}

/**
 * 反馈请求的失败。继承 [IOException] 以便调用方按异常处理，但界面要用 [kind] 和 [message] 分类展示。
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
 * 这里刻意不接受凭证参数：`query_token` 是查看/补充/删除本人反馈的唯一凭据，
 * 一旦进了 Logcat、崩溃报告或诊断包就等于泄露。服务端也只存它的 sha256。
 */
internal object FeedbackLog {
    private const val TAG = "Feedback"

    fun failure(operation: String, error: FeedbackException): String {
        val status = if (error.status != null) " status=${error.status}" else ""
        return "feedback.$operation failed kind=${error.kind}$status"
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

/**
 * 用户端反馈 API 客户端（#695）。
 *
 * 路由与字段全部来自 [FeedbackContract] / docs/FEEDBACK.md，这里不发明字段。
 * 所有方法都在 IO 线程执行，失败抛 [FeedbackException]；不做静默降级，也不伪造成功响应：
 * 生产服务器还没挂反馈路由时，界面必须显示真实的失败并允许手动重试。
 */
class FeedbackClient(
    private val http: OkHttpClient = sharedHttpClient(),
) {
    /** 保留期、容量上限、分类与收集说明。提交前必须展示服务端真值，客户端不写死 180。 */
    suspend fun policy(): FeedbackPolicy {
        val request = Request.Builder().url(FeedbackApi.POLICY).get().build()
        val body = execute("policy", request)
        return runCatching { WireJson.decodeFromString(FeedbackPolicy.serializer(), body) }
            .getOrElse { throw FeedbackException(FeedbackErrorKind.MALFORMED, cause = it) }
    }

    /** 已发布公告，置顶在前。 */
    suspend fun announcements(): List<FeedbackAnnouncement> {
        val request = Request.Builder().url(FeedbackApi.ANNOUNCEMENTS).get().build()
        val body = execute("announcements", request)
        return decodeAnnouncements(body)
    }

    /**
     * 公开信息流：只有用户显式选择公开、且未完成的条目，服务端只给摘要。
     * [before] 是上一页最后一条的 `cursor`，翻页时传。
     */
    suspend fun publicFeed(query: String = "", before: Long? = null, limit: Int? = null): List<FeedbackFeedItem> {
        val builder = FeedbackApi.PUBLIC_FEED.toHttpUrlOrNull()?.newBuilder() ?: return emptyList()
        if (query.isNotBlank()) builder.addQueryParameter("q", query)
        if (before != null && before > 0L) builder.addQueryParameter("before", before.toString())
        if (limit != null && limit > 0) builder.addQueryParameter("limit", limit.toString())
        val request = Request.Builder().url(builder.build().toString()).get().build()
        val body = execute("public", request)
        return runCatching { WireJson.decodeFromString(FeedList.serializer(), body).items }
            .getOrElse { throw FeedbackException(FeedbackErrorKind.MALFORMED, cause = it) }
    }

    /** 提交反馈，返回编号与一次性查询凭证。 */
    suspend fun submit(ticket: SubmitFeedbackRequest): SubmitFeedbackResponse {
        val payload = WireJson.encodeToString(SubmitFeedbackRequest.serializer(), ticket)
        val request = Request.Builder()
            .url(FeedbackApi.SUBMIT)
            .post(payload.toRequestBody(JsonMediaType))
            .header("Accept", "application/json")
            .build()
        val body = execute("submit", request)
        return runCatching { WireJson.decodeFromString(SubmitFeedbackResponse.serializer(), body) }
            .getOrElse { throw FeedbackException(FeedbackErrorKind.MALFORMED, cause = it) }
    }

    /** 凭凭证查自己的反馈：状态、往来消息、附件元数据。 */
    suspend fun ticket(publicId: String, queryToken: String): FeedbackTicket {
        val request = authenticated(FeedbackApi.ticket(publicId), queryToken).get().build()
        val body = execute("ticket", request, credentialScoped = true)
        return runCatching { WireJson.decodeFromString(FeedbackTicket.serializer(), body) }
            .getOrElse { throw FeedbackException(FeedbackErrorKind.MALFORMED, cause = it) }
    }

    /**
     * 追加一条用户补充说明。已完成的反馈会被服务端重新打开。
     * 响应体形状不在契约里，所以不解析；调用方补完重新拉一次详情。
     */
    suspend fun addMessage(publicId: String, queryToken: String, body: String) {
        val payload = WireJson.encodeToString(MessageRequest.serializer(), MessageRequest(body))
        val request = authenticated(FeedbackApi.messages(publicId), queryToken)
            .post(payload.toRequestBody(JsonMediaType))
            .header("Accept", "application/json")
            .build()
        execute("messages", request, credentialScoped = true)
    }

    /** 本人删除：服务端连同回复与截图物理删除，返回 204。 */
    suspend fun delete(publicId: String, queryToken: String) {
        val request = authenticated(FeedbackApi.delete(publicId), queryToken)
            .post(EMPTY_BODY.toRequestBody(JsonMediaType))
            .build()
        execute("delete", request, credentialScoped = true)
    }

    /** 凭凭证取自己的截图。服务端不提供公开直链。 */
    suspend fun attachment(publicId: String, queryToken: String, attachmentId: Long): ByteArray {
        val request = authenticated(FeedbackApi.attachment(publicId, attachmentId), queryToken).get().build()
        return withContext(Dispatchers.IO) {
            call("attachment", request, credentialScoped = true) { response -> response.body.bytes() }
        }
    }

    private fun authenticated(url: String, queryToken: String): Request.Builder =
        Request.Builder().url(url).header(FeedbackApi.TOKEN_HEADER, queryToken)

    private suspend fun execute(
        operation: String,
        request: Request,
        credentialScoped: Boolean = false,
    ): String = withContext(Dispatchers.IO) {
        call(operation, request, credentialScoped) { response -> response.body.string() }
    }

    private fun <T> call(
        operation: String,
        request: Request,
        credentialScoped: Boolean,
        read: (okhttp3.Response) -> T,
    ): T = try {
        http.newCall(request).execute().use { response ->
            if (response.isSuccessful) {
                read(response)
            } else {
                val failure = classifyHttpFailure(
                    code = response.code,
                    retryAfterSeconds = response.header("Retry-After")?.toLongOrNull(),
                    detail = errorDetail(response.body.string()),
                    credentialScoped = credentialScoped,
                )
                FeedbackLog.warn(operation, failure)
                throw failure
            }
        }
    } catch (error: FeedbackException) {
        // 我们自己抛的已经分好类，不能再被当成网络异常重新分类。
        throw error
    } catch (error: IOException) {
        val failure = classifyIoFailure(error)
        FeedbackLog.warn(operation, failure)
        throw failure
    }

    companion object {
        private const val EMPTY_BODY = ""

        // 反馈是低频人工操作：连接慢可以等，读写超时之后要给用户明确的「超时」而不是一直转圈。
        private const val CONNECT_TIMEOUT_SECONDS = 15L
        private const val READ_TIMEOUT_SECONDS = 30L
        private const val WRITE_TIMEOUT_SECONDS = 90L

        @Volatile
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
        code == 413 -> FeedbackErrorKind.REJECTED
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
    val kind = when (error) {
        is SocketTimeoutException -> FeedbackErrorKind.TIMEOUT
        is UnknownHostException, is ConnectException, is SSLException -> FeedbackErrorKind.OFFLINE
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
    // 服务端校验失败时 detail 里有具体原因（正文太短、附件过多……），比默认文案有用。
    FeedbackErrorKind.REJECTED -> detail?.takeIf { it.isNotBlank() } ?: kind.userMessage
    FeedbackErrorKind.RATE_LIMITED -> retryAfterSeconds
        ?.takeIf { it > 0 }
        ?.let { "操作太频繁了，请 $it 秒后再试" }
        ?: kind.userMessage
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
    // FastAPI 的 422 把 detail 给成 [{"loc": [...], "msg": "..."}]，取 msg 拼一句。
    is JsonArray -> element.mapNotNull { item ->
        when (item) {
            is JsonPrimitive -> item.contentOrNull
            is JsonObject -> (item["msg"] as? JsonPrimitive)?.contentOrNull
            else -> null
        }
    }.filter { it.isNotBlank() }.joinToString("；").takeIf { it.isNotBlank() }
    else -> null
}

/** 公告列表。兼容 `{"items": [...]}` 与直接的 `[...]`，缺失字段走 [FeedbackAnnouncement] 的默认值。 */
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
 * 列表里需要的是「哪天提交的」，时区换算交给用户读数字。
 */
internal fun displayTimestamp(raw: String): String {
    val value = raw.trim()
    if (value.isEmpty()) return ""
    val date = value.substringBefore('T')
    val time = value.substringAfter('T', "").take(5)
    return if (time.length == 5) "$date $time" else date
}
