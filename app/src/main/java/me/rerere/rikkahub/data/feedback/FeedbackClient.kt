package me.rerere.rikkahub.data.feedback

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 反馈服务端的默认入口，与匿名统计、诊断共用同一台主机。 */
const val FEEDBACK_BASE_URL = "https://8.133.167.195/telemetry"

/** 一条反馈在客户端侧的完整状态。 */
@Serializable
data class FeedbackDetail(
    @SerialName("public_id") val publicId: String,
    val category: String,
    val status: String,
    val visibility: String = "private",
    val body: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("app_version") val appVersion: String = "",
    @SerialName("sdk_major") val sdkMajor: Int = 0,
    val contact: String? = null,
    val messages: List<FeedbackMessage> = emptyList(),
    val attachments: List<FeedbackAttachment> = emptyList(),
    val notice: String? = null,
)

@Serializable
data class FeedbackMessage(
    val role: String,
    val body: String,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class FeedbackAttachment(
    val id: Int,
    val mime: String,
    val size: Long,
)

@Serializable
data class FeedbackCreated(
    @SerialName("public_id") val publicId: String,
    @SerialName("query_token") val queryToken: String,
    val status: String = "open",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("retention_days") val retentionDays: Int = 180,
)

@Serializable
data class FeedbackPolicy(
    @SerialName("retention_days") val retentionDays: Int = 180,
    @SerialName("max_body_chars") val maxBodyChars: Int = 4000,
    @SerialName("min_body_chars") val minBodyChars: Int = 4,
    @SerialName("max_attachments") val maxAttachments: Int = 3,
    @SerialName("max_attachment_bytes") val maxAttachmentBytes: Long = 4L * 1024 * 1024,
    val categories: List<String> = listOf("bug", "feature", "ui", "performance", "other"),
    val notice: String = "",
)

@Serializable
data class Announcement(
    val id: Int,
    val title: String,
    val body: String,
    val pinned: Boolean = false,
    val published: Boolean = true,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class PublicFeedback(
    @SerialName("public_id") val publicId: String,
    val category: String,
    val status: String,
    @SerialName("created_at") val createdAt: String,
    val excerpt: String,
    val replies: Int = 0,
)

@Serializable
data class PublicFeed(val items: List<PublicFeedback> = emptyList())

@Serializable
data class AnnouncementList(val items: List<Announcement> = emptyList())

@Serializable
data class FeedbackAdminItem(
    val id: Int,
    @SerialName("public_id") val publicId: String,
    val category: String,
    val status: String,
    val visibility: String = "private",
    val body: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("app_version") val appVersion: String = "",
    @SerialName("sdk_major") val sdkMajor: Int = 0,
    @SerialName("has_contact") val hasContact: Boolean = false,
    val attachments: Int = 0,
)

@Serializable
data class FeedbackStats(
    val total: Int = 0,
    @SerialName("by_status") val byStatus: Map<String, Int> = emptyMap(),
    @SerialName("by_category") val byCategory: Map<String, Int> = emptyMap(),
    val attachments: Int = 0,
)

@Serializable
data class FeedbackAdminPageData(
    val items: List<FeedbackAdminItem> = emptyList(),
    val stats: FeedbackStats = FeedbackStats(),
)

@Serializable
data class FeedbackAdminDetail(
    val id: Int = 0,
    @SerialName("public_id") val publicId: String = "",
    val category: String = "",
    val status: String = "open",
    val visibility: String = "private",
    val body: String = "",
    val contact: String? = null,
    val messages: List<FeedbackMessage> = emptyList(),
    val attachments: List<FeedbackAttachment> = emptyList(),
    val diagnostics: String? = null,
    @SerialName("app_version") val appVersion: String = "",
    @SerialName("created_at") val createdAt: String = "",
)

/** 用户正在编辑的草稿。正文与是否公开都由用户自己决定，默认私密。 */
data class FeedbackDraft(
    val category: String,
    val body: String,
    val contact: String? = null,
    val visibility: String = "private",
    val diagnostics: Map<String, String> = emptyMap(),
    val attachments: List<FeedbackAttachmentUpload> = emptyList(),
)

@Serializable
data class FeedbackAttachmentUpload(
    val mime: String,
    @SerialName("data_base64") val dataBase64: String,
)

@Serializable
data class FeedbackSubmitBody(
    val category: String,
    val body: String,
    val contact: String? = null,
    @SerialName("app_version") val appVersion: String,
    @SerialName("sdk_major") val sdkMajor: Int,
    val locale: String,
    val visibility: String,
    val diagnostics: Map<String, String>,
    val attachments: List<FeedbackAttachmentUpload>,
)

/**
 * 结果只有三种：成功、服务端明确拒绝（带状态码与真实错误）、网络失败。
 *
 * 调用方必须把后两种都显示给用户并允许手动重试——不允许把失败吞掉假装提交成功。
 */
sealed interface FeedbackResult<out T> {
    data class Ok<T>(val value: T) : FeedbackResult<T>

    data class Failed(
        val code: Int,
        val message: String,
        val retryAfterSeconds: Long? = null,
    ) : FeedbackResult<Nothing>

    data class Offline(val message: String) : FeedbackResult<Nothing>
}

/** 便于 JVM 单测替换的最小传输层。 */
interface FeedbackTransport {
    suspend fun execute(
        method: String,
        url: String,
        body: String?,
        headers: Map<String, String>,
    ): FeedbackReply
}

data class FeedbackReply(
    val code: Int,
    val body: String,
    val retryAfterSeconds: Long? = null,
)

class OkHttpFeedbackTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
) : FeedbackTransport {
    private val mediaType = "application/json; charset=utf-8".toMediaType()

    override suspend fun execute(
        method: String,
        url: String,
        body: String?,
        headers: Map<String, String>,
    ): FeedbackReply = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url).header("Accept", "application/json")
        headers.forEach { (key, value) -> builder.header(key, value) }
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post((body ?: "{}").toRequestBody(mediaType))
            "PATCH" -> builder.patch((body ?: "{}").toRequestBody(mediaType))
            "DELETE" -> builder.delete()
            else -> error("不支持的方法 $method")
        }
        client.newCall(builder.build()).execute().use { response ->
            // 错误体也要读：服务端的中文说明要原样展示给用户
            val text = response.body?.string().orEmpty()
            FeedbackReply(
                code = response.code,
                body = text,
                retryAfterSeconds = response.header("Retry-After")?.toLongOrNull(),
            )
        }
    }
}

/**
 * 反馈接口客户端。刻意不依赖 Android API：JVM 单测里用假 transport 就能跑全部分支。
 */
class FeedbackClient(
    private val transport: FeedbackTransport = OkHttpFeedbackTransport(),
    private val baseUrl: String = FEEDBACK_BASE_URL,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    },
) {
    private fun url(path: String): String = baseUrl.trimEnd('/') + path

    suspend fun policy(): FeedbackResult<FeedbackPolicy> = get("/v1/feedback/policy")

    suspend fun submit(
        draft: FeedbackDraft,
        appVersion: String,
        sdkMajor: Int,
        locale: String,
    ): FeedbackResult<FeedbackCreated> {
        val body = FeedbackSubmitBody(
            category = draft.category,
            body = draft.body.trim(),
            contact = draft.contact?.trim()?.takeIf { it.isNotEmpty() },
            appVersion = appVersion,
            sdkMajor = sdkMajor,
            locale = locale,
            visibility = draft.visibility,
            diagnostics = draft.diagnostics,
            attachments = draft.attachments,
        )
        return call("POST", "/v1/feedback", json.encodeToString(body))
    }

    suspend fun fetch(publicId: String, token: String): FeedbackResult<FeedbackDetail> =
        call("GET", "/v1/feedback/$publicId", null, tokenHeader(token))

    suspend fun addMessage(
        publicId: String,
        token: String,
        message: String,
    ): FeedbackResult<FeedbackDetail> =
        call(
            "POST",
            "/v1/feedback/$publicId/messages",
            json.encodeToString(MessageBody(message.trim())),
            tokenHeader(token),
        )

    suspend fun deleteOwn(publicId: String, token: String): FeedbackResult<Unit> =
        callUnit("POST", "/v1/feedback/$publicId/delete", null, tokenHeader(token))

    suspend fun announcements(): FeedbackResult<List<Announcement>> =
        get<AnnouncementList>("/v1/feedback/announcements").map { it.items }

    suspend fun publicFeed(
        query: String? = null,
        before: Int? = null,
    ): FeedbackResult<List<PublicFeedback>> {
        val params = buildList {
            if (!query.isNullOrBlank()) add("q=" + encode(query))
            if (before != null) add("before=$before")
            add("limit=30")
        }
        return get<PublicFeed>("/v1/feedback/public?" + params.joinToString("&")).map { it.items }
    }

    // ---- 管理端 ------------------------------------------------------------

    suspend fun adminList(
        adminToken: String,
        status: String? = null,
        category: String? = null,
        query: String? = null,
        before: Int? = null,
    ): FeedbackResult<FeedbackAdminPageData> {
        val params = buildList {
            if (!status.isNullOrBlank()) add("status=$status")
            if (!category.isNullOrBlank()) add("category=$category")
            if (!query.isNullOrBlank()) add("q=" + encode(query))
            if (before != null) add("before=$before")
            add("limit=30")
        }
        return call(
            "GET",
            "/admin/api/feedback?" + params.joinToString("&"),
            null,
            adminHeader(adminToken),
        )
    }

    suspend fun adminDetail(adminToken: String, id: Int): FeedbackResult<FeedbackAdminDetail> =
        call("GET", "/admin/api/feedback/$id", null, adminHeader(adminToken))

    suspend fun adminReply(adminToken: String, id: Int, message: String): FeedbackResult<Unit> =
        callUnit(
            "POST",
            "/admin/api/feedback/$id/reply",
            json.encodeToString(MessageBody(message.trim())),
            adminHeader(adminToken),
        )

    suspend fun adminSetStatus(adminToken: String, id: Int, status: String): FeedbackResult<Unit> =
        callUnit(
            "PATCH",
            "/admin/api/feedback/$id",
            json.encodeToString(StatusBody(status)),
            adminHeader(adminToken),
        )

    suspend fun adminDelete(adminToken: String, id: Int): FeedbackResult<Unit> =
        callUnit("DELETE", "/admin/api/feedback/$id", null, adminHeader(adminToken))

    suspend fun adminAnnouncements(adminToken: String): FeedbackResult<List<Announcement>> =
        call<AnnouncementList>("GET", "/admin/api/announcements", null, adminHeader(adminToken))
            .map { it.items }

    suspend fun adminCreateAnnouncement(
        adminToken: String,
        title: String,
        body: String,
        pinned: Boolean,
        published: Boolean = true,
    ): FeedbackResult<Announcement> =
        call(
            "POST",
            "/admin/api/announcements",
            json.encodeToString(AnnouncementBody(title, body, pinned, published)),
            adminHeader(adminToken),
        )

    suspend fun adminUpdateAnnouncement(
        adminToken: String,
        id: Int,
        title: String,
        body: String,
        pinned: Boolean,
        published: Boolean,
    ): FeedbackResult<Announcement> =
        call(
            "PATCH",
            "/admin/api/announcements/$id",
            json.encodeToString(AnnouncementBody(title, body, pinned, published)),
            adminHeader(adminToken),
        )

    suspend fun adminDeleteAnnouncement(adminToken: String, id: Int): FeedbackResult<Unit> =
        callUnit("DELETE", "/admin/api/announcements/$id", null, adminHeader(adminToken))

    /** 管理端截图直链。需要 Bearer 头，只能交给带鉴权的加载器，不能外泄。 */
    fun adminAttachmentUrl(id: Int, attachmentId: Int): String =
        url("/admin/api/feedback/$id/attachments/$attachmentId")

    // ---- 内部 --------------------------------------------------------------

    private fun tokenHeader(token: String) = mapOf("X-Feedback-Token" to token)

    private fun adminHeader(token: String) = mapOf("Authorization" to "Bearer ${token.trim()}")

    private fun encode(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8")

    private suspend inline fun <reified T> get(path: String): FeedbackResult<T> =
        call("GET", path, null)

    private suspend inline fun <reified T> call(
        method: String,
        path: String,
        payload: String?,
        headers: Map<String, String> = emptyMap(),
    ): FeedbackResult<T> {
        return when (val reply = execute(method, path, payload, headers)) {
            is FeedbackResult.Ok -> runCatching { json.decodeFromString<T>(reply.value) }
                .fold(
                    onSuccess = { FeedbackResult.Ok(it) },
                    onFailure = { FeedbackResult.Failed(-1, "服务端返回了无法解析的数据") },
                )

            is FeedbackResult.Failed -> reply
            is FeedbackResult.Offline -> reply
        }
    }

    private suspend fun callUnit(
        method: String,
        path: String,
        payload: String?,
        headers: Map<String, String>,
    ): FeedbackResult<Unit> {
        return when (val reply = execute(method, path, payload, headers)) {
            is FeedbackResult.Ok -> FeedbackResult.Ok(Unit)
            is FeedbackResult.Failed -> reply
            is FeedbackResult.Offline -> reply
        }
    }

    private suspend fun execute(
        method: String,
        path: String,
        body: String?,
        headers: Map<String, String> = emptyMap(),
    ): FeedbackResult<String> {
        val reply = try {
            transport.execute(method, url(path), body, headers)
        } catch (e: IOException) {
            return FeedbackResult.Offline(e.message ?: "网络不可用")
        }
        return if (reply.code in 200..299) {
            FeedbackResult.Ok(reply.body)
        } else {
            FeedbackResult.Failed(
                code = reply.code,
                message = errorMessage(reply),
                retryAfterSeconds = reply.retryAfterSeconds,
            )
        }
    }

    private fun errorMessage(reply: FeedbackReply): String {
        val parsed = runCatching {
            (json.parseToJsonElement(reply.body) as? JsonObject)
                ?.get("detail")
                ?.let { detail -> (detail as? JsonPrimitive)?.content }
        }.getOrNull()
        if (!parsed.isNullOrBlank()) return parsed
        return when (reply.code) {
            401, 403 -> "没有权限（凭证不符或已失效）"
            404 -> "反馈不存在或已被删除"
            413 -> "内容或截图超过大小上限"
            422 -> "内容不符合要求，请检查后重试"
            429 -> "操作过于频繁，请稍后再试"
            in 500..599 -> "服务端暂时不可用（${reply.code}）"
            else -> "请求失败（${reply.code}）"
        }
    }
}

@Serializable
private data class MessageBody(val body: String)

@Serializable
private data class StatusBody(val status: String)

@Serializable
private data class AnnouncementBody(
    val title: String,
    val body: String,
    val pinned: Boolean,
    val published: Boolean = true,
)

private inline fun <T, R> FeedbackResult<T>.map(transform: (T) -> R): FeedbackResult<R> = when (this) {
    is FeedbackResult.Ok -> FeedbackResult.Ok(transform(value))
    is FeedbackResult.Failed -> this
    is FeedbackResult.Offline -> this
}
