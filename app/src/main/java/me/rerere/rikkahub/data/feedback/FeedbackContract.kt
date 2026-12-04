package me.rerere.rikkahub.data.feedback

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 帮助与反馈的**双端契约**（#695）。
 *
 * 这里只放「服务端与客户端都说同一件事」的部分：枚举的线上值、字段名、路径前缀。
 * 用户端（ui/pages/feedback）与开发者后台（ui/pages/setting/SettingFeedbackAdminPage）
 * 都只依赖本文件，不互相引用，避免两个模块各自发明字段名。
 *
 * 服务端实现见 telemetry-server/app/feedback.py，逐字对照 docs/FEEDBACK.md。
 */
object FeedbackApi {
    /**
     * 复用 #638 已部署的同一台服务端与 HTTPS，只是不同路由前缀。
     * 反馈的存储、权限、保留策略独立，不进入技术诊断聚合表。
     */
    const val BASE = "https://8.133.167.195/telemetry/feedback"

    // —— 用户端（无需登录，凭私密凭证查询自己的工单）——
    const val ANNOUNCEMENTS = "$BASE/v1/announcements"
    const val TICKETS = "$BASE/v1/tickets"

    fun ticket(credential: String) = "$BASE/v1/tickets/$credential"
    fun ticketNotes(credential: String) = "$BASE/v1/tickets/$credential/notes"
    fun attachment(credential: String, attachmentId: Long) =
        "$BASE/v1/tickets/$credential/attachments/$attachmentId"

    // —— 管理端（Bearer TELEMETRY_ADMIN_TOKEN，与统计/诊断共用同一枚令牌）——
    const val ADMIN_TICKETS = "$BASE/admin/api/tickets"
    const val ADMIN_ANNOUNCEMENTS = "$BASE/admin/api/announcements"

    fun adminTicket(id: Long) = "$BASE/admin/api/tickets/$id"
    fun adminTicketReplies(id: Long) = "$BASE/admin/api/tickets/$id/replies"

    /** 单张截图上限：服务端同样按这个值校验，客户端先截断再上传，不把超大图塞进请求。 */
    const val MAX_SCREENSHOT_BYTES = 2 * 1024 * 1024

    /** 单次提交最多几张截图。 */
    const val MAX_SCREENSHOTS = 3

    /** 正文与标题的长度上限，与服务端 pydantic 约束一一对应。 */
    const val MAX_TITLE_CHARS = 120
    const val MAX_BODY_CHARS = 4000
    const val MAX_CONTACT_CHARS = 120
}

/** 反馈分类：与 issue 里列的五类一一对应，线上值固定，改动要双端同时改。 */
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
 * 工单状态。用户侧只读展示，管理端可写。
 * `needs_info` 表示开发者要用户补充说明，用户端会显示「补充说明」输入框。
 */
enum class FeedbackStatus(val wire: String) {
    OPEN("open"),
    IN_PROGRESS("in_progress"),
    NEEDS_INFO("needs_info"),
    DONE("done"),
    ;

    companion object {
        fun fromWire(value: String): FeedbackStatus =
            entries.firstOrNull { it.wire == value } ?: OPEN
    }
}

@Serializable
data class FeedbackAnnouncement(
    val id: Long,
    val title: String,
    val body: String,
    val pinned: Boolean = false,
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class FeedbackReply(
    val id: Long = 0,
    /** `user` 或 `developer`；用户端据此决定气泡朝向。 */
    val author: String = "developer",
    val body: String = "",
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class FeedbackAttachmentMeta(
    val id: Long,
    @SerialName("content_type") val contentType: String = "image/png",
    val size: Int = 0,
)

@Serializable
data class FeedbackTicket(
    val id: Long = 0,
    /** 服务端随机生成的展示编号，如 RM-7K3QF2。不可用于查询，仅用于人读。 */
    val code: String = "",
    val category: String = FeedbackCategory.OTHER.wire,
    val title: String = "",
    val body: String = "",
    val status: String = FeedbackStatus.OPEN.wire,
    val contact: String? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    val replies: List<FeedbackReply> = emptyList(),
    val attachments: List<FeedbackAttachmentMeta> = emptyList(),
) {
    val categoryValue: FeedbackCategory get() = FeedbackCategory.fromWire(category)
    val statusValue: FeedbackStatus get() = FeedbackStatus.fromWire(status)
}

/**
 * 「我的反馈」本地索引：只存凭证和人类可读的摘要。
 * 凭证是查询私人内容的唯一凭据，**绝不**写日志、不进诊断包、不外发。
 */
@Serializable
data class MyFeedbackEntry(
    val credential: String,
    val code: String,
    val title: String,
    val category: String,
    val submittedAt: String,
)

@Serializable
data class SubmitTicketRequest(
    val category: String,
    val title: String,
    val body: String,
    val contact: String? = null,
    /** PNG/JPEG 的 base64（不带 data: 前缀）。服务端会剥掉 EXIF 再落盘。 */
    val screenshots: List<String> = emptyList(),
    /** 用户单独授权后附带的白名单技术诊断文本；不勾选就是 null。 */
    val diagnostics: String? = null,
    /** 明确记录用户本次是否授权附带诊断，服务端留存用于审计。 */
    val diagnosticsConsent: Boolean = false,
)

@Serializable
data class SubmitTicketResponse(
    val code: String,
    val credential: String,
)

@Serializable
data class AnnouncementList(
    val items: List<FeedbackAnnouncement> = emptyList(),
)

@Serializable
data class TicketList(
    val items: List<FeedbackTicket> = emptyList(),
)

@Serializable
data class AdminTicketList(
    val items: List<FeedbackTicket> = emptyList(),
    val counts: Map<String, Int> = emptyMap(),
)

@Serializable
data class ErrorBody(
    val detail: String? = null,
    val error: String? = null,
)

@Serializable
data class AdminReplyRequest(
    val body: String,
)

@Serializable
data class AdminTicketUpdate(
    val status: String? = null,
    val pinned: Boolean? = null,
)

@Serializable
data class AnnouncementUpsert(
    val title: String,
    val body: String,
    val pinned: Boolean = false,
)
