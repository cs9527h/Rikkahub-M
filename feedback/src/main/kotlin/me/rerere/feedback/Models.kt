package me.rerere.feedback

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** 反馈类型。与服务端 `type` 字段的取值一一对应，不额外做本地映射表。 */
enum class FeedbackType(val api: String) {
    BUG("bug"),
    FEATURE("feature"),
    UI("ui"),
    PERFORMANCE("perf"),
    OTHER("other");

    companion object {
        fun from(raw: String?): FeedbackType = entries.firstOrNull { it.api == raw } ?: OTHER
    }
}

/** 问题处理状态。「已回复」不是状态，是时间线里有没有开发者消息。 */
enum class FeedbackStatus(val api: String) {
    PENDING("pending"),
    ACCEPTED("accepted"),
    IN_PROGRESS("in_progress"),
    RESOLVED("resolved"),
    WONT_FIX("wontfix");

    companion object {
        fun from(raw: String?): FeedbackStatus = entries.firstOrNull { it.api == raw } ?: PENDING
    }
}

/** 公开审核状态：用户选 public 只是申请，approved 才真的出现在公开信息流。 */
enum class PublicState(val api: String) {
    NONE("none"),
    PENDING("pending"),
    APPROVED("approved"),
    REJECTED("rejected");

    companion object {
        fun from(raw: String?): PublicState = entries.firstOrNull { it.api == raw } ?: NONE
    }
}

enum class FeedbackVisibility(val api: String) { PRIVATE("private"), PUBLIC("public") }

@Serializable
data class FeedbackImage(
    @SerialName("url") val url: String,
    val width: Int = 0,
    val height: Int = 0,
    val bytes: Long = 0,
)

@Serializable
data class FeedbackMessage(
    val id: Long = 0,
    val author: String = "system",
    val body: String = "",
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class FeedbackItem(
    val no: String,
    val type: String = "other",
    val title: String = "",
    val body: String = "",
    val status: String = "pending",
    val visibility: String = "private",
    @SerialName("public_state") val publicState: String = "none",
    val pinned: Boolean = false,
    val helpful: Int = 0,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("resolved_version") val resolvedVersion: String? = null,
    val nickname: String = "",
    val images: List<FeedbackImage> = emptyList(),
    val messages: List<FeedbackMessage> = emptyList(),
    @SerialName("is_owner") val isOwner: Boolean = false,
    val contact: String? = null,
    val diagnostics: DiagnosticsPayload? = null,
) {
    val feedbackType: FeedbackType get() = FeedbackType.from(type)
    val feedbackStatus: FeedbackStatus get() = FeedbackStatus.from(status)
    val publicStateEnum: PublicState get() = PublicState.from(publicState)
    val hasDeveloperReply: Boolean get() = messages.any { it.author == "dev" }
}

@Serializable
data class FeedbackPage(
    val total: Int = 0,
    val page: Int = 1,
    val size: Int = 10,
    val items: List<FeedbackItem> = emptyList(),
)

@Serializable
data class Announcement(
    val no: String,
    val kind: String = "announcement",
    val title: String = "",
    val body: String = "",
    val version: String? = null,
    val url: String? = null,
    val pinned: Boolean = false,
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class AnnouncementPage(
    val total: Int = 0,
    val page: Int = 1,
    val size: Int = 20,
    val items: List<Announcement> = emptyList(),
)

@Serializable
data class FeedbackPolicy(
    @SerialName("resolved_days") val resolvedDays: Int = 180,
    @SerialName("unresolved_days") val unresolvedDays: Int = 365,
    val collect: List<String> = emptyList(),
    val optional: List<String> = emptyList(),
    val receiver: String = "",
    val purpose: String = "",
    val delete: String = "",
    @SerialName("public_rule") val publicRule: String = "",
)

/** 技术诊断：只允许这些白名单字段离开设备，服务端也会二次校验。 */
@Serializable
data class DiagnosticsPayload(
    @SerialName("app_version") val appVersion: String? = null,
    @SerialName("sdk_major") val sdkMajor: Int? = null,
    val abi: String? = null,
    @SerialName("device_tier") val deviceTier: Int? = null,
    val metrics: Map<String, Double> = emptyMap(),
) {
    fun toJson(): String = FeedbackJson.encodeToString(serializer(), this)

    companion object {
        private val FeedbackJson = kotlinx.serialization.json.Json {
            encodeDefaults = false
            ignoreUnknownKeys = true
        }

        /** 用户可在提交前预览到的实际内容，与上传体完全一致。 */
        fun preview(
            appVersion: String,
            sdkMajor: Int,
            abi: String?,
            deviceTier: Int?,
            metrics: Map<String, Double> = emptyMap(),
        ): DiagnosticsPayload = DiagnosticsPayload(
            appVersion = appVersion.take(32),
            sdkMajor = sdkMajor,
            abi = abi,
            deviceTier = deviceTier,
            metrics = metrics.filterKeys { it in ALLOWED_METRICS }.mapValues { (_, v) -> v },
        )

        val ALLOWED_METRICS = setOf(
            "startup_ms", "first_frame_ms", "jank_ratio", "mem_mb", "db_size_mb",
            "chat_count_bucket", "crash_count", "anr_count", "apk_mb",
        )
    }
}

@Serializable
data class SessionCreated(val credential: String, @SerialName("created_at") val createdAt: String = "")

@Serializable
data class RestoreResult(
    val ok: Boolean = false,
    @SerialName("feedback_count") val feedbackCount: Int = 0,
    @SerialName("created_at") val createdAt: String = "",
)

/** 上传的一张图；[data] 必须是已压缩的字节，客户端不把原始大图直接扔上去。 */
data class ImagePart(val fileName: String, val bytes: ByteArray, val mime: String = "image/jpeg") {
    override fun equals(other: Any?): Boolean =
        other is ImagePart && fileName == other.fileName && bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = 31 * fileName.hashCode() + bytes.contentHashCode()
}

data class SubmitRequest(
    val type: FeedbackType,
    val title: String,
    val body: String,
    val visibility: FeedbackVisibility = FeedbackVisibility.PRIVATE,
    val contact: String? = null,
    val diagnosticsJson: String? = null,
    val images: List<ImagePart> = emptyList(),
)

@Serializable
data class AdminStats(
    @SerialName("by_status") val byStatus: Map<String, Int> = emptyMap(),
    @SerialName("by_type") val byType: Map<String, Int> = emptyMap(),
    @SerialName("pending_public") val pendingPublic: Int = 0,
    val today: Int = 0,
)

@Serializable
data class TelemetryStats(
    @SerialName("installs_total") val installsTotal: Int = 0,
    @SerialName("new_installs_30d") val newInstalls30d: Int = 0,
    val dau: Int = 0,
    val wau: Int = 0,
    val mau: Int = 0,
    val series: List<DailyPoint> = emptyList(),
    val versions: Map<String, Int> = emptyMap(),
    val sdk: Map<String, Int> = emptyMap(),
    val paused: Boolean = false,
) {
    @Serializable
    data class DailyPoint(val day: String = "", val active: Int = 0)
}

/** 统一的、可展示的错误。message 直接来自服务端 detail，不含堆栈与内部路径。 */
class FeedbackException(
    val kind: Kind,
    override val message: String,
    val httpCode: Int = 0,
) : Exception(message) {
    enum class Kind { NETWORK, UNAUTHORIZED, FORBIDDEN, NOT_FOUND, RATE_LIMITED, INVALID, SERVER }
}
