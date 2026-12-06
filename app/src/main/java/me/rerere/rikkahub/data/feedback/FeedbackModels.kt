package me.rerere.rikkahub.data.feedback

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * #695 应用内反馈的线上模型，字段与 `docs/FEEDBACK.md` / `telemetry-server/app/feedback.py`
 * 一一对应。服务端已合入 master；客户端不再自造接口。
 */
enum class FeedbackCategory(val wire: String) {
    BUG("bug"),
    FEATURE("feature"),
    UI("ui"),
    PERFORMANCE("performance"),
    OTHER("other");

    companion object {
        fun fromWire(value: String?): FeedbackCategory =
            entries.firstOrNull { it.wire == value } ?: OTHER
    }
}

enum class FeedbackStatus(val wire: String) {
    OPEN("open"),
    REPLIED("replied"),
    RESOLVED("resolved");

    companion object {
        fun fromWire(value: String?): FeedbackStatus =
            entries.firstOrNull { it.wire == value } ?: OPEN
    }
}

@Serializable
data class FeedbackAttachmentRef(
    val id: Long,
    val mime: String = "",
    val size: Long = 0,
)

/** 详情/管理员条目；公开列表另有 [PublicFeedbackItem]，两者字段刻意不混用。 */
@Serializable
data class FeedbackItem(
    @SerialName("public_id") val publicId: String = "",
    val id: Long? = null,
    val category: String = "other",
    val status: String = "open",
    val visibility: String = "private",
    val body: String? = null,
    val excerpt: String? = null,
    val title: String? = null,
    val pinned: Boolean = false,
    val replies: Int = 0,
    val cursor: Long? = null,
    val contact: String? = null,
    @SerialName("app_version") val appVersion: String? = null,
    @SerialName("sdk_major") val sdkMajor: Int? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    val attachments: List<FeedbackAttachmentRef> = emptyList(),
    val diagnostics: JsonElement? = null,
    val notice: String? = null,
    val messages: List<FeedbackMessage> = emptyList(),
) {
    val categoryEnum: FeedbackCategory get() = FeedbackCategory.fromWire(category)
    val statusEnum: FeedbackStatus get() = FeedbackStatus.fromWire(status)
    val isPublic: Boolean get() = visibility == "public"
}

@Serializable
data class FeedbackMessage(
    val role: String = "user",
    val body: String = "",
    @SerialName("created_at") val createdAt: String = "",
)

/** 公开信息流只给摘要，没有正文、联系方式、截图。 */
@Serializable
data class PublicFeedbackItem(
    @SerialName("public_id") val publicId: String,
    val category: String = "other",
    val status: String = "open",
    @SerialName("created_at") val createdAt: String = "",
    val excerpt: String = "",
    val title: String? = null,
    val pinned: Boolean = false,
    val replies: Int = 0,
    val cursor: Long? = null,
) {
    val categoryEnum: FeedbackCategory get() = FeedbackCategory.fromWire(category)
    val statusEnum: FeedbackStatus get() = FeedbackStatus.fromWire(status)
}

@Serializable
data class PublicFeedResponse(
    val items: List<PublicFeedbackItem> = emptyList(),
    /**
     * 服务端显式告知是否还有下一页；旧服务端没有该字段时为 null，
     * 客户端按「本页是否满页」保守推断，宁可多请求一次也不能漏内容。
     */
    @SerialName("has_more") val hasMore: Boolean? = null,
    @SerialName("next_cursor") val nextCursor: Long? = null,
)

@Serializable
data class Announcement(
    val id: Long,
    val title: String = "",
    val body: String = "",
    val pinned: Boolean = false,
    val published: Boolean = true,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class AnnouncementListResponse(
    val items: List<Announcement> = emptyList(),
)

@Serializable
data class SubmitResponse(
    @SerialName("public_id") val publicId: String,
    @SerialName("query_token") val queryToken: String,
    val status: String = "open",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("retention_days") val retentionDays: Int = 180,
    val notice: String = "",
)

@Serializable
data class FeedbackPolicy(
    @SerialName("retention_days") val retentionDays: Int = 180,
    @SerialName("max_body_chars") val maxBodyChars: Int = 4000,
    @SerialName("min_body_chars") val minBodyChars: Int = 4,
    @SerialName("max_attachments") val maxAttachments: Int = 3,
    @SerialName("max_attachment_bytes") val maxAttachmentBytes: Long = 4L * 1024 * 1024,
    val categories: List<String> = emptyList(),
    val notice: String = "",
)

@Serializable
data class FeedbackStats(
    val total: Int = 0,
    @SerialName("by_status") val byStatus: Map<String, Int> = emptyMap(),
    @SerialName("by_category") val byCategory: Map<String, Int> = emptyMap(),
    val attachments: Int = 0,
    @SerialName("oldest_open") val oldestOpen: String? = null,
)

/**
 * 管理员列表条目：与详情不同，列表把 `attachments` 压成数量、把联系方式压成
 * `has_contact` 布尔位，正文是全文。字段以 `feedback.py::admin_list` 为准。
 */
@Serializable
data class AdminFeedbackItem(
    val id: Long,
    @SerialName("public_id") val publicId: String = "",
    val category: String = "other",
    val status: String = "open",
    val visibility: String = "private",
    val body: String = "",
    val excerpt: String? = null,
    val title: String? = null,
    val pinned: Boolean = false,
    @SerialName("has_contact") val hasContact: Boolean = false,
    val attachments: Int = 0,
    @SerialName("app_version") val appVersion: String? = null,
    @SerialName("sdk_major") val sdkMajor: Int? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    val cursor: Long? = null,
) {
    val categoryEnum: FeedbackCategory get() = FeedbackCategory.fromWire(category)
    val statusEnum: FeedbackStatus get() = FeedbackStatus.fromWire(status)
}

@Serializable
data class AdminFeedbackListResponse(
    val items: List<AdminFeedbackItem> = emptyList(),
    val stats: FeedbackStats = FeedbackStats(),
    @SerialName("has_more") val hasMore: Boolean = false,
    @SerialName("next_cursor") val nextCursor: Long? = null,
)

/** 180 天到期后被清理的反馈快照，管理员可整条恢复。 */
@Serializable
data class ArchivedFeedbackItem(
    @SerialName("archive_id") val archiveId: Long,
    @SerialName("public_id") val publicId: String = "",
    val category: String = "other",
    val title: String? = null,
    val excerpt: String = "",
    val status: String = "open",
    val visibility: String = "private",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("archived_at") val archivedAt: String = "",
) {
    val categoryEnum: FeedbackCategory get() = FeedbackCategory.fromWire(category)
    val statusEnum: FeedbackStatus get() = FeedbackStatus.fromWire(status)
}

@Serializable
data class ArchiveListResponse(val items: List<ArchivedFeedbackItem> = emptyList())

@Serializable
data class StatusPatch(val status: String? = null, val pinned: Boolean? = null)

/** 本机保存的「我的反馈」索引：服务端没有 /mine，只有凭凭证按编号查询。 */
@Serializable
data class MyFeedbackRecord(
    @SerialName("public_id") val publicId: String,
    val token: String,
    val category: String = "other",
    val status: String = "open",
    @SerialName("created_at") val createdAt: String = "",
    val excerpt: String = "",
)

/** 提交前本地校验；服务端仍会独立校验，这里只拦明显错误。 */
data class FeedbackDraft(
    val category: FeedbackCategory = FeedbackCategory.BUG,
    val title: String = "",
    val body: String = "",
    val contact: String = "",
    val visibilityPublic: Boolean = false,
    val attachDiagnostics: Boolean = false,
    val attachments: List<FeedbackAttachmentPayload> = emptyList(),
) {
    fun validate(policy: FeedbackPolicy? = null): String? {
        val min = policy?.minBodyChars ?: MIN_BODY
        val max = policy?.maxBodyChars ?: MAX_BODY
        val maxAttachments = policy?.maxAttachments ?: MAX_ATTACHMENTS
        val maxBytes = policy?.maxAttachmentBytes ?: MAX_ATTACHMENT_BYTES
        return when {
            title.trim().length > MAX_TITLE -> "title_too_long"
            body.trim().length < min -> "body_too_short"
            body.trim().length > max -> "body_too_long"
            contact.length > MAX_CONTACT -> "contact_too_long"
            attachments.size > maxAttachments -> "too_many_attachments"
            attachments.any { it.bytes.size > maxBytes } -> "attachment_too_large"
            else -> null
        }
    }

    fun isValid(policy: FeedbackPolicy? = null): Boolean = validate(policy) == null

    companion object {
        const val MAX_TITLE = 80
        const val MIN_BODY = 4
        const val MAX_BODY = 4_000
        const val MAX_CONTACT = 120
        const val MAX_ATTACHMENTS = 3
        const val MAX_ATTACHMENT_BYTES = 4L * 1024 * 1024
    }
}

/** 已在本机去掉元数据并重新编码的图片。 */
data class FeedbackAttachmentPayload(
    val mime: String,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean =
        other is FeedbackAttachmentPayload && mime == other.mime && bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = 31 * mime.hashCode() + bytes.contentHashCode()
}
