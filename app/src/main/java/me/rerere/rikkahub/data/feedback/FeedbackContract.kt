package me.rerere.rikkahub.data.feedback

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 帮助与反馈的**双端契约**（#695）。
 *
 * 权威来源是服务端已合入的实现：`telemetry-server/app/feedback.py` 与 `docs/FEEDBACK.md`
 * （master 上那份 95 行的契约）。这里只把「服务端说的事」翻译成 Kotlin：路径、字段名、
 * 枚举线上值、上限。**任何字段名改动都必须先改服务端与文档**，否则客户端会安静地 422。
 *
 * 角色分工：
 * - 用户端（`ui/pages/feedback`）只用到 `FeedbackApi` 的用户段 + `FeedbackTicket`；
 * - 开发者后台（`ui/pages/setting/SettingFeedbackAdminPage`）只用管理段 + `AdminFeedbackItem`。
 * 两边共享本文件，不互相 import。
 */
object FeedbackApi {
    /**
     * 复用 #638 已部署的同一台服务端与 HTTPS：统计看板走 `/telemetry/admin/api/stats`，
     * 反馈挂同一进程、同 SQLite 文件、同一枚 `TELEMETRY_ADMIN_TOKEN`，但路由/表/保留独立。
     */
    const val BASE = "https://8.133.167.195/telemetry"

    // —— 用户端：无需登录；查询/补充/删除都靠创建时返回的 query_token（只存 sha256）——
    const val POLICY = "$BASE/v1/feedback/policy"
    const val SUBMIT = "$BASE/v1/feedback"
    const val ANNOUNCEMENTS = "$BASE/v1/feedback/announcements"
    const val PUBLIC_FEED = "$BASE/v1/feedback/public"

    fun ticket(publicId: String) = "$BASE/v1/feedback/$publicId"
    fun messages(publicId: String) = "$BASE/v1/feedback/$publicId/messages"
    fun delete(publicId: String) = "$BASE/v1/feedback/$publicId/delete"
    fun attachment(publicId: String, attachmentId: Long) =
        "$BASE/v1/feedback/$publicId/attachments/$attachmentId"

    /** 凭证走请求头，不进 URL：避免出现在任何访问日志/分享链接里。 */
    const val TOKEN_HEADER = "X-Feedback-Token"

    // —— 管理端：Bearer TELEMETRY_ADMIN_TOKEN，与统计看板、技术诊断共用 ——
    const val ADMIN_TICKETS = "$BASE/admin/api/feedback"
    const val ADMIN_ANNOUNCEMENTS = "$BASE/admin/api/announcements"
    const val ADMIN_TOKEN_HEADER = "Authorization"

    fun adminTicket(id: Long) = "$BASE/admin/api/feedback/$id"
    fun adminReply(id: Long) = "$BASE/admin/api/feedback/$id/reply"
    fun adminAttachment(id: Long, attachmentId: Long) =
        "$BASE/admin/api/feedback/$id/attachments/$attachmentId"
    fun adminAnnouncement(id: Long) = "$BASE/admin/api/announcements/$id"

    /** 服务端真值兜底：拿到 `/policy` 之前只用于表单占位，不做校验。 */
    const val DEFAULT_RETENTION_DAYS = 180

    /** 单张截图上限 4 MiB（服务端 `MAX_ATTACHMENT_BYTES`）。 */
    const val MAX_SCREENSHOT_BYTES = 4 * 1024 * 1024

    /** 单次提交最多 3 张（服务端 `MAX_ATTACHMENTS`）。 */
    const val MAX_SCREENSHOTS = 3

    /** 正文 4–4000 字（服务端 `MIN_BODY_CHARS` / `MAX_BODY_CHARS`）。 */
    const val MIN_BODY_CHARS = 4
    const val MAX_BODY_CHARS = 4000
    const val MAX_CONTACT_CHARS = 120
}

/** 反馈分类：与服务端 `CATEGORIES` 一一对应。 */
enum class FeedbackCategory(val wire: String) {
    BUG("bug"),
    FEATURE("feature"),
    UI("ui"),
    PERFORMANCE("performance"),
    OTHER("other"),
    ;

    companion object {
        fun fromWire(value: String): FeedbackCategory =
            entries.firstOrNull { it.wire == value } ?: OTHER
    }
}

/**
 * 工单状态：服务端只有三个值。
 * `replied` 表示开发者已回复，`resolved` 表示已完成；用户补充说明会把 `resolved` 重新打开。
 */
enum class FeedbackStatus(val wire: String) {
    OPEN("open"),
    REPLIED("replied"),
    RESOLVED("resolved"),
    ;

    companion object {
        fun fromWire(value: String): FeedbackStatus =
            entries.firstOrNull { it.wire == value } ?: OPEN
    }
}

/** 公开信息流只展示用户显式选择公开、且未完成的条目；联系方式与截图永不出现。 */
enum class FeedbackVisibility(val wire: String) {
    PRIVATE("private"),
    PUBLIC("public"),
}

/** `GET /v1/feedback/policy`：提交前必须展示的「服务端真值」。 */
@Serializable
data class FeedbackPolicy(
    @SerialName("retention_days") val retentionDays: Int = FeedbackApi.DEFAULT_RETENTION_DAYS,
    @SerialName("max_body_chars") val maxBodyChars: Int = FeedbackApi.MAX_BODY_CHARS,
    @SerialName("min_body_chars") val minBodyChars: Int = FeedbackApi.MIN_BODY_CHARS,
    @SerialName("max_attachments") val maxAttachments: Int = FeedbackApi.MAX_SCREENSHOTS,
    @SerialName("max_attachment_bytes") val maxAttachmentBytes: Int = FeedbackApi.MAX_SCREENSHOT_BYTES,
    val categories: List<String> = emptyList(),
    val notice: String = "",
)

@Serializable
data class FeedbackAnnouncement(
    val id: Long,
    val title: String,
    val body: String,
    val pinned: Boolean = false,
    val published: Boolean = true,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class FeedbackMessage(
    /** `user` 或 `admin`（开发者回复）。 */
    val role: String = "user",
    val body: String = "",
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class FeedbackAttachmentMeta(
    val id: Long,
    val mime: String = "image/png",
    val size: Int = 0,
)

/** `GET /v1/feedback/{public_id}`（带 `X-Feedback-Token`）。 */
@Serializable
data class FeedbackTicket(
    @SerialName("public_id") val publicId: String = "",
    val category: String = FeedbackCategory.OTHER.wire,
    val status: String = FeedbackStatus.OPEN.wire,
    val visibility: String = FeedbackVisibility.PRIVATE.wire,
    val body: String = "",
    val contact: String? = null,
    @SerialName("app_version") val appVersion: String = "",
    @SerialName("sdk_major") val sdkMajor: Int = 0,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    val messages: List<FeedbackMessage> = emptyList(),
    val attachments: List<FeedbackAttachmentMeta> = emptyList(),
    val notice: String = "",
) {
    val categoryValue: FeedbackCategory get() = FeedbackCategory.fromWire(category)
    val statusValue: FeedbackStatus get() = FeedbackStatus.fromWire(status)
}

/**
 * 「我的反馈」本地索引：只存编号 + 凭证 + 摘要。
 * [queryToken] 是查看/补充/删除的唯一凭据，**绝不**写日志、不进诊断包、不放进任何分享内容。
 */
@Serializable
data class MyFeedbackEntry(
    val publicId: String,
    val queryToken: String,
    val category: String,
    val excerpt: String,
    val submittedAt: String,
    @SerialName("retention_days") val retentionDays: Int = FeedbackApi.DEFAULT_RETENTION_DAYS,
)

@Serializable
data class FeedbackAttachmentIn(
    val mime: String,
    @SerialName("data_base64") val dataBase64: String,
)

@Serializable
data class SubmitFeedbackRequest(
    val category: String,
    val body: String,
    val contact: String? = null,
    @SerialName("app_version") val appVersion: String,
    @SerialName("sdk_major") val sdkMajor: Int,
    val locale: String? = null,
    /** 默认私密：只有用户显式选「允许公开正文」才发 public。 */
    val visibility: String = FeedbackVisibility.PRIVATE.wire,
    /** 只允许扁平的白名单标量（服务端会再筛一遍，≤40 项）。 */
    val diagnostics: Map<String, String>? = null,
    val attachments: List<FeedbackAttachmentIn> = emptyList(),
)

@Serializable
data class SubmitFeedbackResponse(
    @SerialName("public_id") val publicId: String,
    @SerialName("query_token") val queryToken: String,
    val status: String = FeedbackStatus.OPEN.wire,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("retention_days") val retentionDays: Int = FeedbackApi.DEFAULT_RETENTION_DAYS,
    val notice: String = "",
)

/** 公开信息流条目：只有摘要，没有联系方式与截图。 */
@Serializable
data class FeedbackFeedItem(
    @SerialName("public_id") val publicId: String,
    val category: String = FeedbackCategory.OTHER.wire,
    val status: String = FeedbackStatus.OPEN.wire,
    val excerpt: String = "",
    @SerialName("created_at") val createdAt: String = "",
    val replies: Int = 0,
    val cursor: Long = 0,
)

@Serializable
data class AnnouncementList(val items: List<FeedbackAnnouncement> = emptyList())

@Serializable
data class FeedList(val items: List<FeedbackFeedItem> = emptyList())

@Serializable
data class MessageRequest(val body: String)

/** 管理端列表条目。 */
@Serializable
data class AdminFeedbackItem(
    val id: Long,
    @SerialName("public_id") val publicId: String = "",
    val category: String = FeedbackCategory.OTHER.wire,
    val status: String = FeedbackStatus.OPEN.wire,
    val visibility: String = FeedbackVisibility.PRIVATE.wire,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    val body: String = "",
    @SerialName("app_version") val appVersion: String = "",
    @SerialName("sdk_major") val sdkMajor: Int = 0,
    @SerialName("has_contact") val hasContact: Boolean = false,
    /** 列表里是附件数量；详情里是附件元数据，见 [AdminFeedbackDetail]。 */
    val attachments: Int = 0,
    val cursor: Long = 0,
) {
    val categoryValue: FeedbackCategory get() = FeedbackCategory.fromWire(category)
    val statusValue: FeedbackStatus get() = FeedbackStatus.fromWire(status)
}

@Serializable
data class AdminFeedbackStats(
    val total: Int = 0,
    @SerialName("by_status") val byStatus: Map<String, Int> = emptyMap(),
    @SerialName("by_category") val byCategory: Map<String, Int> = emptyMap(),
    val attachments: Int = 0,
    @SerialName("oldest_open") val oldestOpen: String? = null,
)

@Serializable
data class AdminFeedbackList(
    val items: List<AdminFeedbackItem> = emptyList(),
    val stats: AdminFeedbackStats = AdminFeedbackStats(),
)

@Serializable
data class AdminFeedbackDetail(
    val id: Long = 0,
    @SerialName("public_id") val publicId: String = "",
    val category: String = FeedbackCategory.OTHER.wire,
    val status: String = FeedbackStatus.OPEN.wire,
    val visibility: String = FeedbackVisibility.PRIVATE.wire,
    val body: String = "",
    val contact: String? = null,
    @SerialName("app_version") val appVersion: String = "",
    @SerialName("sdk_major") val sdkMajor: Int = 0,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    val messages: List<FeedbackMessage> = emptyList(),
    val attachments: List<FeedbackAttachmentMeta> = emptyList(),
    val notice: String = "",
) {
    val categoryValue: FeedbackCategory get() = FeedbackCategory.fromWire(category)
    val statusValue: FeedbackStatus get() = FeedbackStatus.fromWire(status)
}

@Serializable
data class AdminStatusUpdate(val status: String)

@Serializable
data class AdminAnnouncementUpsert(
    val title: String,
    val body: String,
    val pinned: Boolean = false,
    val published: Boolean = true,
)

/** 服务端错误体：FastAPI 用 `detail`，自定义兜底用 `error`。 */
@Serializable
data class ErrorBody(
    val detail: String? = null,
    val error: String? = null,
)
