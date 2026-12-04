package me.rerere.rikkahub.data.feedback

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * 管理端失败分类。界面按 [AdminErrorKind] 选提示文案，不看异常字符串：
 * 「密码不对」要能把用户引回令牌卡片，限流和 5xx 要允许重试，网络与超时要区分开。
 */
enum class AdminErrorKind {
    /** 401/403：令牌不对，或服务端没配 `TELEMETRY_ADMIN_TOKEN`。 */
    UNAUTHORIZED,

    /** 429：管理端同样受限流保护。 */
    RATE_LIMITED,

    /** 5xx：服务端出错，可重试。 */
    SERVER,

    /** 连不上、DNS 失败、连接被重置。 */
    NETWORK,

    /** 超时。 */
    TIMEOUT,

    /** 4xx（除 401/403/429）或响应不是可解析的 JSON。 */
    BAD_RESPONSE,
}

class AdminApiException(
    val kind: AdminErrorKind,
    message: String,
    val statusCode: Int = 0,
    /** 服务端 `detail`/`error` 字段，可能为空；界面把它附在统一文案后面，不吞掉真实原因。 */
    val detail: String? = null,
) : Exception(message)

/**
 * 管理端 JSON 解析与错误分类。纯函数、不联网——JVM 单测直接对着字符串断言。
 */
object FeedbackAdminCodec {
    val json: Json = Json { ignoreUnknownKeys = true }

    fun tickets(body: String): AdminFeedbackList =
        runCatching { json.decodeFromString<AdminFeedbackList>(body) }.getOrElse {
            throw AdminApiException(
                AdminErrorKind.BAD_RESPONSE,
                "反馈列表解析失败",
                detail = it.message,
            )
        }

    fun ticket(body: String): AdminFeedbackDetail =
        runCatching { json.decodeFromString<AdminFeedbackDetail>(body) }.getOrElse {
            throw AdminApiException(
                AdminErrorKind.BAD_RESPONSE,
                "反馈详情解析失败",
                detail = it.message,
            )
        }

    /** 服务端可能回 `{items:[...]}`，也可能直接回数组；两种都认。 */
    fun announcements(body: String): List<FeedbackAnnouncement> {
        val root = element(body)
        return runCatching {
            when (root) {
                is JsonArray -> json.decodeFromString<List<FeedbackAnnouncement>>(body)
                is JsonObject -> json.decodeFromString<AnnouncementList>(body).items
                else -> emptyList()
            }
        }.getOrElse {
            throw AdminApiException(
                AdminErrorKind.BAD_RESPONSE,
                "公告列表解析失败",
                detail = it.message,
            )
        }
    }

    fun errorDetail(body: String): String? {
        if (body.isBlank()) return null
        val parsed = runCatching { json.decodeFromString<ErrorBody>(body) }.getOrNull()
        val named = (parsed?.detail ?: parsed?.error)?.takeIf { it.isNotBlank() }
        return named ?: body.trim().take(160).takeIf { it.isNotBlank() }
    }

    fun failure(statusCode: Int, body: String): AdminApiException {
        val kind = when {
            statusCode == 401 || statusCode == 403 -> AdminErrorKind.UNAUTHORIZED
            statusCode == 429 -> AdminErrorKind.RATE_LIMITED
            statusCode in 500..599 -> AdminErrorKind.SERVER
            else -> AdminErrorKind.BAD_RESPONSE
        }
        val base = when (kind) {
            AdminErrorKind.UNAUTHORIZED -> "密码不对，或服务端未启用管理接口"
            AdminErrorKind.RATE_LIMITED -> "操作太频繁，稍后再试"
            AdminErrorKind.SERVER -> "服务端出错"
            AdminErrorKind.NETWORK -> "网络不可用"
            AdminErrorKind.TIMEOUT -> "请求超时"
            AdminErrorKind.BAD_RESPONSE -> "服务端返回 $statusCode"
        }
        val detail = errorDetail(body)
        val message = if (detail.isNullOrBlank()) base else "$base：$detail"
        return AdminApiException(kind, message, statusCode = statusCode, detail = detail)
    }

    private fun element(body: String): JsonElement =
        runCatching { json.parseToJsonElement(body) }.getOrElse {
            throw AdminApiException(
                AdminErrorKind.BAD_RESPONSE,
                "服务端返回的不是 JSON",
                detail = it.message,
            )
        }
}

/** 一个状态流转目标。[reopen] 为真时界面显示「重新打开」。 */
data class StatusTransition(
    val target: FeedbackStatus,
    val reopen: Boolean = false,
)

/**
 * 状态流转表。服务端只有 `open`/`replied`/`resolved` 三个值，这里写成纯数据，
 * 好在 JVM 单测里断言，不靠界面猜：
 *
 * - 待处理 → 已回复 / 已完成
 * - 已回复 → 已完成 / 重新打开
 * - 已完成 → 重新打开 / 标记已回复
 */
object FeedbackStatusFlow {
    fun transitions(current: FeedbackStatus): List<StatusTransition> = when (current) {
        FeedbackStatus.OPEN -> listOf(
            StatusTransition(FeedbackStatus.REPLIED),
            StatusTransition(FeedbackStatus.RESOLVED),
        )

        FeedbackStatus.REPLIED -> listOf(
            StatusTransition(FeedbackStatus.RESOLVED),
            StatusTransition(FeedbackStatus.OPEN, reopen = true),
        )

        FeedbackStatus.RESOLVED -> listOf(
            StatusTransition(FeedbackStatus.OPEN, reopen = true),
            StatusTransition(FeedbackStatus.REPLIED),
        )
    }
}

private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

private val EMPTY_JSON_BODY: RequestBody = "{}".toRequestBody(JSON_MEDIA_TYPE)

private val adminHttpClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .writeTimeout(20, TimeUnit.SECONDS)
    .build()

/**
 * 管理端 OkHttp 客户端（#695）。
 *
 * 逐字对照 `FeedbackContract.FeedbackApi` 的管理段：令牌与统计看板、技术诊断是同一枚
 * `TELEMETRY_ADMIN_TOKEN`，由 [me.rerere.rikkahub.utils.DeveloperOptions] 保存在本机；
 * 每次请求带 `Authorization: Bearer`，令牌**不进 URL、不进日志**。
 *
 * 失败一律抛 [AdminApiException]，由界面显示真实原因，不做假成功。
 */
class FeedbackAdminClient(
    private val token: String,
    private val client: OkHttpClient = adminHttpClient,
) {
    suspend fun listTickets(
        status: FeedbackStatus? = null,
        category: FeedbackCategory? = null,
        query: String = "",
        limit: Int = 100,
        before: Long? = null,
    ): AdminFeedbackList {
        val url = FeedbackApi.ADMIN_TICKETS.toHttpUrl().newBuilder().apply {
            status?.let { addQueryParameter("status", it.wire) }
            category?.let { addQueryParameter("category", it.wire) }
            if (query.isNotBlank()) addQueryParameter("q", query.trim())
            addQueryParameter("limit", limit.toString())
            before?.let { addQueryParameter("before", it.toString()) }
        }.build()
        return FeedbackAdminCodec.tickets(execute("GET", url.toString()))
    }

    suspend fun getTicket(id: Long): AdminFeedbackDetail =
        FeedbackAdminCodec.ticket(execute("GET", FeedbackApi.adminTicket(id)))

    /** 开发者回复；服务端会把状态自动推到 `replied`，请求体里不带状态。 */
    suspend fun reply(id: Long, body: String) {
        val payload = FeedbackAdminCodec.json.encodeToString(MessageRequest(body = body))
        execute("POST", FeedbackApi.adminReply(id), payload)
    }

    suspend fun updateStatus(id: Long, status: FeedbackStatus) {
        val payload = FeedbackAdminCodec.json.encodeToString(AdminStatusUpdate(status.wire))
        execute("PATCH", FeedbackApi.adminTicket(id), payload)
    }

    suspend fun deleteTicket(id: Long) {
        execute("DELETE", FeedbackApi.adminTicket(id))
    }

    /**
     * 取附件字节。管理端路由要 Bearer 令牌，所以不能把 URL 直接丢给图片加载器：
     * 这里自己取字节，界面再解码，令牌永远不出现在 URL 或日志里。
     */
    suspend fun attachmentBytes(id: Long, attachmentId: Long): ByteArray =
        executeBytes("GET", FeedbackApi.adminAttachment(id, attachmentId))

    suspend fun listAnnouncements(): List<FeedbackAnnouncement> =
        FeedbackAdminCodec.announcements(execute("GET", FeedbackApi.ADMIN_ANNOUNCEMENTS))

    suspend fun createAnnouncement(
        title: String,
        body: String,
        pinned: Boolean,
        published: Boolean,
    ) {
        val payload = FeedbackAdminCodec.json.encodeToString(
            AdminAnnouncementUpsert(title = title, body = body, pinned = pinned, published = published),
        )
        execute("POST", FeedbackApi.ADMIN_ANNOUNCEMENTS, payload)
    }

    suspend fun updateAnnouncement(
        id: Long,
        title: String,
        body: String,
        pinned: Boolean,
        published: Boolean,
    ) {
        val payload = FeedbackAdminCodec.json.encodeToString(
            AdminAnnouncementUpsert(title = title, body = body, pinned = pinned, published = published),
        )
        execute("PATCH", FeedbackApi.adminAnnouncement(id), payload)
    }

    suspend fun deleteAnnouncement(id: Long) {
        execute("DELETE", FeedbackApi.adminAnnouncement(id))
    }

    private suspend fun execute(method: String, url: String, body: String? = null): String =
        String(request(method, url, body), Charsets.UTF_8)

    private suspend fun executeBytes(method: String, url: String): ByteArray =
        request(method, url, null)

    private suspend fun request(method: String, url: String, body: String?): ByteArray =
        withContext(Dispatchers.IO) {
            val builder = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
            val payload = body?.toRequestBody(JSON_MEDIA_TYPE)
            when (method) {
                "GET" -> builder.get()
                "POST" -> builder.post(payload ?: EMPTY_JSON_BODY)
                "PATCH" -> builder.patch(payload ?: EMPTY_JSON_BODY)
                "DELETE" -> builder.delete()
                else -> throw IllegalArgumentException("不支持的方法 $method")
            }
            val response = try {
                client.newCall(builder.build()).execute()
            } catch (timeout: SocketTimeoutException) {
                throw AdminApiException(AdminErrorKind.TIMEOUT, "请求超时：${timeout.message.orEmpty()}")
            } catch (io: IOException) {
                throw AdminApiException(AdminErrorKind.NETWORK, "网络不可用：${io.message.orEmpty()}")
            }
            response.use {
                if (!it.isSuccessful) {
                    val text = runCatching { it.body.string() }.getOrDefault("")
                    throw FeedbackAdminCodec.failure(it.code, text)
                }
                it.body.bytes()
            }
        }
}
