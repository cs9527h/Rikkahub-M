package me.rerere.rikkahub.data.feedback

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import me.rerere.rikkahub.utils.JsonInstant
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * #695 反馈 API 客户端，对齐 `telemetry-server/app/feedback.py`。
 *
 * 凭据头固定 `X-Feedback-Token`；管理员复用 `Authorization: Bearer <TELEMETRY_ADMIN_TOKEN>`。
 * 请求体由 [FeedbackPayloads] 纯函数构造，JVM 单测可直接断言字段名。
 */
class FeedbackApi(
    baseUrl: String = DEFAULT_BASE_URL,
    private val client: OkHttpClient = defaultClient(),
    private val json: Json = JsonInstant,
) {
    private val base: HttpUrl = baseUrl.trimEnd('/').toHttpUrl()

    private fun url(path: String): HttpUrl.Builder = base.newBuilder().addPathSegments(path.trimStart('/'))

    suspend fun policy(): FeedbackPolicy = execute(
        Request.Builder().url(url("v1/feedback/policy").build()).get().build(),
    ) { body -> json.decodeFromString(FeedbackPolicy.serializer(), body) }

    suspend fun submit(payload: SubmitPayload): SubmitResponse = execute(
        Request.Builder()
            .url(url("v1/feedback").build())
            .post(json.encodeToString(SubmitPayload.serializer(), payload).toRequestBody(JSON))
            .build(),
    ) { body -> json.decodeFromString(SubmitResponse.serializer(), body) }

    suspend fun publicFeed(
        limit: Int = 20,
        before: Long? = null,
        beforePinned: Boolean? = null,
        query: String = "",
    ): PublicFeedResponse =
        execute(
            Request.Builder()
                .url(
                    url("v1/feedback/public").apply {
                        addQueryParameter("limit", limit.coerceIn(1, 50).toString())
                        if (before != null) {
                            addQueryParameter("before", before.toString())
                            // 置顶与 id 共同构成游标；旧服务端会忽略这个参数。
                            if (beforePinned != null) {
                                addQueryParameter("before_pinned", beforePinned.toString())
                            }
                        }
                        if (query.isNotBlank()) addQueryParameter("q", query.take(60))
                    }.build()
                )
                .get()
                .build(),
        ) { body -> json.decodeFromString(PublicFeedResponse.serializer(), body) }

    suspend fun announcements(): AnnouncementListResponse = execute(
        Request.Builder().url(url("v1/feedback/announcements").build()).get().build(),
    ) { body -> json.decodeFromString(AnnouncementListResponse.serializer(), body) }

    suspend fun detail(publicId: String, token: String): FeedbackItem = execute(
        Request.Builder()
            .url(url("v1/feedback/$publicId").build())
            .header(TOKEN_HEADER, token)
            .get()
            .build(),
    ) { body -> json.decodeFromString(FeedbackItem.serializer(), body) }

    /** 公开条目的匿名只读详情：不带凭证，服务端只回公开字段（无联系方式、无截图）。 */
    suspend fun detailPublic(publicId: String): FeedbackItem = execute(
        Request.Builder()
            .url(url("v1/feedback/$publicId").build())
            .get()
            .build(),
    ) { body -> json.decodeFromString(FeedbackItem.serializer(), body) }

    suspend fun appendMessage(publicId: String, token: String, body: String): FeedbackItem = execute(
        Request.Builder()
            .url(url("v1/feedback/$publicId/messages").build())
            .header(TOKEN_HEADER, token)
            .post(json.encodeToString(MessagePayload.serializer(), MessagePayload(body.trim())).toRequestBody(JSON))
            .build(),
    ) { text -> json.decodeFromString(FeedbackItem.serializer(), text) }

    suspend fun deleteOwn(publicId: String, token: String): Unit = execute(
        Request.Builder()
            .url(url("v1/feedback/$publicId/delete").build())
            .header(TOKEN_HEADER, token)
            .post("{}".toRequestBody(JSON))
            .build(),
    ) { }

    suspend fun ownerAttachment(publicId: String, attachmentId: Long, token: String): ByteArray = bytes(
        Request.Builder()
            .url(url("v1/feedback/$publicId/attachments/$attachmentId").build())
            .header(TOKEN_HEADER, token)
            .get()
            .build(),
    )

    // ---- 管理员 ----

    suspend fun adminArchive(
        adminToken: String,
        limit: Int = 50,
        query: String = "",
    ): ArchiveListResponse = execute(
        Request.Builder()
            .url(
                url("admin/api/feedback/archive").apply {
                    addQueryParameter("limit", limit.coerceIn(1, 100).toString())
                    if (query.isNotBlank()) addQueryParameter("q", query.trim().take(80))
                }.build()
            )
            .header("Authorization", "Bearer $adminToken")
            .get()
            .build(),
    ) { body -> json.decodeFromString(ArchiveListResponse.serializer(), body) }

    suspend fun adminRestoreArchive(adminToken: String, archiveId: Long): FeedbackItem = execute(
        Request.Builder()
            .url(url("admin/api/feedback/archive/$archiveId/restore").build())
            .header("Authorization", "Bearer $adminToken")
            .post("{}".toRequestBody(JSON))
            .build(),
    ) { body -> json.decodeFromString(FeedbackItem.serializer(), body) }

    suspend fun adminList(
        adminToken: String,
        status: String? = null,
        category: String? = null,
        query: String = "",
        limit: Int = 20,
        before: Long? = null,
    ): AdminFeedbackListResponse = execute(
        Request.Builder()
            .url(
                url("admin/api/feedback").apply {
                    addQueryParameter("limit", limit.coerceIn(1, 50).toString())
                    if (!status.isNullOrBlank()) addQueryParameter("status", status)
                    if (!category.isNullOrBlank()) addQueryParameter("category", category)
                    if (query.isNotBlank()) addQueryParameter("q", query.take(60))
                    if (before != null) addQueryParameter("before", before.toString())
                }.build()
            )
            .admin(adminToken)
            .get()
            .build(),
    ) { body -> json.decodeFromString(AdminFeedbackListResponse.serializer(), body) }

    suspend fun adminDetail(adminToken: String, feedbackId: Long): FeedbackItem = execute(
        Request.Builder()
            .url(url("admin/api/feedback/$feedbackId").build())
            .admin(adminToken)
            .get()
            .build(),
    ) { body -> json.decodeFromString(FeedbackItem.serializer(), body) }

    suspend fun adminReply(adminToken: String, feedbackId: Long, body: String): FeedbackItem = execute(
        Request.Builder()
            .url(url("admin/api/feedback/$feedbackId/reply").build())
            .admin(adminToken)
            .post(json.encodeToString(MessagePayload.serializer(), MessagePayload(body.trim())).toRequestBody(JSON))
            .build(),
    ) { text -> json.decodeFromString(FeedbackItem.serializer(), text) }

    suspend fun adminSetStatus(adminToken: String, feedbackId: Long, status: String): Unit =
        adminPatch(adminToken, feedbackId, status = status)

    suspend fun adminSetPinned(adminToken: String, feedbackId: Long, pinned: Boolean): Unit =
        adminPatch(adminToken, feedbackId, pinned = pinned)

    private suspend fun adminPatch(
        adminToken: String,
        feedbackId: Long,
        status: String? = null,
        pinned: Boolean? = null,
    ): Unit = execute(
        Request.Builder()
            .url(url("admin/api/feedback/$feedbackId").build())
            .admin(adminToken)
            .patch(
                json.encodeToString(StatusPatch.serializer(), StatusPatch(status, pinned)).toRequestBody(JSON)
            )
            .build(),
    ) { }

    suspend fun adminDelete(adminToken: String, feedbackId: Long): Unit = execute(
        Request.Builder()
            .url(url("admin/api/feedback/$feedbackId").build())
            .admin(adminToken)
            .delete()
            .build(),
    ) { }

    suspend fun adminAttachment(adminToken: String, feedbackId: Long, attachmentId: Long): ByteArray = bytes(
        Request.Builder()
            .url(url("admin/api/feedback/$feedbackId/attachments/$attachmentId").build())
            .admin(adminToken)
            .get()
            .build(),
    )

    suspend fun adminAnnouncements(adminToken: String): AnnouncementListResponse = execute(
        Request.Builder().url(url("admin/api/announcements").build()).admin(adminToken).get().build(),
    ) { body -> json.decodeFromString(AnnouncementListResponse.serializer(), body) }

    suspend fun adminCreateAnnouncement(adminToken: String, payload: AnnouncementPayload): Announcement = execute(
        Request.Builder()
            .url(url("admin/api/announcements").build())
            .admin(adminToken)
            .post(json.encodeToString(AnnouncementPayload.serializer(), payload).toRequestBody(JSON))
            .build(),
    ) { body -> json.decodeFromString(Announcement.serializer(), body) }

    suspend fun adminUpdateAnnouncement(
        adminToken: String,
        id: Long,
        payload: AnnouncementPayload,
    ): Announcement = execute(
        Request.Builder()
            .url(url("admin/api/announcements/$id").build())
            .admin(adminToken)
            .patch(json.encodeToString(AnnouncementPayload.serializer(), payload).toRequestBody(JSON))
            .build(),
    ) { body -> json.decodeFromString(Announcement.serializer(), body) }

    suspend fun adminDeleteAnnouncement(adminToken: String, id: Long): Unit = execute(
        Request.Builder().url(url("admin/api/announcements/$id").build()).admin(adminToken).delete().build(),
    ) { }

    private fun Request.Builder.admin(token: String): Request.Builder =
        header("Authorization", "Bearer $token")

    private suspend fun <T> execute(request: Request, parse: (String) -> T): T = withContext(Dispatchers.IO) {
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw errorOf(response.code, text)
            parse(text)
        }
    }

    private suspend fun bytes(request: Request): ByteArray = withContext(Dispatchers.IO) {
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw errorOf(response.code, response.body?.string().orEmpty())
            response.body?.bytes() ?: ByteArray(0)
        }
    }

    private fun errorOf(status: Int, text: String): FeedbackApiException {
        val detail = runCatching {
            json.parseToJsonElement(text).let { element ->
                (element as? kotlinx.serialization.json.JsonObject)
                    ?.get("detail")?.toString()?.trim('"')
                    ?: element.toString().trim('"')
            }
        }.getOrNull()
        return FeedbackApiException(
            status = status,
            code = when (status) {
                401, 403 -> "unauthorized"
                404 -> "not_found"
                409 -> "conflict"
                413 -> "payload_too_large"
                422 -> "invalid_request"
                429 -> "rate_limited"
                else -> if (status >= 500) "server_error" else "invalid_request"
            },
            detail = detail.orEmpty().take(300),
        )
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://8.133.167.195/telemetry"
        const val TOKEN_HEADER = "X-Feedback-Token"
        private val JSON = "application/json; charset=utf-8".toMediaType()

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
}

class FeedbackApiException(
    val status: Int,
    val code: String,
    val detail: String = "",
) : IOException("feedback $code ($status)")

@Serializable
data class SubmitPayload(
    val category: String,
    val title: String? = null,
    val body: String,
    val contact: String? = null,
    @SerialName("app_version") val appVersion: String,
    @SerialName("sdk_major") val sdkMajor: Int,
    val locale: String? = null,
    val visibility: String = "private",
    val diagnostics: JsonElement? = null,
    val attachments: List<AttachmentPayload> = emptyList(),
)

@Serializable
data class AttachmentPayload(
    val mime: String,
    @SerialName("data_base64") val dataBase64: String,
)

@Serializable
data class MessagePayload(val body: String)

@Serializable
data class AnnouncementPayload(
    val title: String,
    val body: String,
    val pinned: Boolean = false,
    val published: Boolean = true,
)

/** 纯函数：草稿 → 请求体，便于断言实际发出的字段。 */
object FeedbackPayloads {
    fun submit(
        draft: FeedbackDraft,
        appVersion: String,
        sdkMajor: Int,
        locale: String? = null,
        diagnostics: JsonElement? = null,
    ): SubmitPayload = SubmitPayload(
        category = draft.category.wire,
        title = draft.title.trim().ifBlank { null },
        body = draft.body.trim(),
        contact = draft.contact.trim().ifBlank { null },
        appVersion = appVersion,
        sdkMajor = sdkMajor,
        locale = locale,
        visibility = if (draft.visibilityPublic) "public" else "private",
        diagnostics = diagnostics.takeIf { draft.attachDiagnostics },
        attachments = draft.attachments.map {
            AttachmentPayload(mime = it.mime, dataBase64 = Base64.getEncoder().encodeToString(it.bytes))
        },
    )
}
