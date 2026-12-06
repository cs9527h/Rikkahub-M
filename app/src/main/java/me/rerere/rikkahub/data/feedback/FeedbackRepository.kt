package me.rerere.rikkahub.data.feedback

import android.content.Context
import android.os.Build
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.utils.DeveloperOptions
import me.rerere.rikkahub.utils.DiagnosticsMetrics
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.utils.SecureTokenStore
import java.util.Locale

/**
 * #695 反馈仓库。
 *
 * 服务端没有 `/mine`：提交成功后客户端把 `public_id + query_token` 加密存在本机，
 * 「我的」按编号逐个查详情；卸载或清数据后这些凭证不可恢复（服务端只存 sha256）。
 * 管理员令牌与统计后台共用 [DeveloperOptions]，不额外建账号体系。
 */
class FeedbackRepository(
    private val context: Context,
    private val api: FeedbackApi = FeedbackApi(),
    private val json: Json = JsonInstant,
) {
    fun adminToken(): String? = DeveloperOptions.adminToken(context)

    fun hasAdminToken(): Boolean = !adminToken().isNullOrBlank()

    fun saveAdminToken(token: String) = DeveloperOptions.setAdminToken(context, token)

    fun clearAdminToken() = DeveloperOptions.clearAdminToken(context)

    suspend fun verifyAdmin(token: String): Result<Unit> = runCatching {
        api.adminList(adminToken = token, limit = 1)
        Unit
    }

    suspend fun policy(): Result<FeedbackPolicy> = runCatching { api.policy() }

    suspend fun submit(draft: FeedbackDraft, policy: FeedbackPolicy? = null): Result<SubmitResponse> = runCatching {
        val error = draft.validate(policy)
        require(error == null) { error ?: "invalid" }
        val payload = FeedbackPayloads.submit(
            draft = draft,
            appVersion = BuildConfig.VERSION_NAME,
            sdkMajor = Build.VERSION.SDK_INT,
            locale = Locale.getDefault().toLanguageTag(),
            diagnostics = if (draft.attachDiagnostics) diagnosticsSnapshot() else null,
        )
        api.submit(payload).also { response ->
            saveRecord(
                MyFeedbackRecord(
                    publicId = response.publicId,
                    token = response.queryToken,
                    category = draft.category.wire,
                    status = response.status,
                    createdAt = response.createdAt,
                    excerpt = draft.body.trim().take(160),
                )
            )
        }
    }

    fun myRecords(): List<MyFeedbackRecord> {
        val raw = SecureTokenStore.get(context, KEY_MY_FEEDBACK) ?: return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(MyFeedbackRecord.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    /** 逐个刷新自己的反馈状态；单条失败保留本地缓存，不影响其它条目。 */
    suspend fun refreshMine(): List<FeedbackItem> {
        val records = myRecords()
        if (records.isEmpty()) return emptyList()
        val refreshed = records.map { record ->
            runCatching { api.detail(record.publicId, record.token) }
                .onSuccess { item ->
                    updateRecord(record.copy(status = item.status, excerpt = item.body?.take(160) ?: record.excerpt))
                }
                .getOrNull()
                ?: FeedbackItem(
                    publicId = record.publicId,
                    category = record.category,
                    status = record.status,
                    createdAt = record.createdAt,
                    excerpt = record.excerpt,
                )
        }
        return refreshed
    }

    /** 本机是否有这条反馈的查询凭证：有才显示补充说明/删除，否则按公开条目只读。 */
    fun hasLocalToken(publicId: String): Boolean =
        myRecords().any { it.publicId == publicId && it.token.isNotBlank() }

    suspend fun detail(publicId: String): Result<FeedbackItem> = runCatching {
        val token = myRecords().firstOrNull { it.publicId == publicId }?.token
        // 自己的走带凭证的完整详情；别人的公开条目匿名只读，不再因为缺少本地凭证就整页失败
        if (token.isNullOrBlank()) api.detailPublic(publicId) else api.detail(publicId, token)
    }

    suspend fun appendMessage(publicId: String, body: String): Result<FeedbackItem> = runCatching {
        require(body.isNotBlank()) { "empty_message" }
        api.appendMessage(publicId, requireToken(publicId), body)
    }

    suspend fun delete(publicId: String): Result<Unit> = runCatching {
        api.deleteOwn(publicId, requireToken(publicId))
        removeRecord(publicId)
    }

    suspend fun attachment(publicId: String, attachmentId: Long): Result<ByteArray> = runCatching {
        api.ownerAttachment(publicId, attachmentId, requireToken(publicId))
    }

    suspend fun publicFeed(
        query: String = "",
        before: Long? = null,
        beforePinned: Boolean? = null,
    ): Result<PublicFeedResponse> =
        runCatching { api.publicFeed(query = query, before = before, beforePinned = beforePinned) }

    suspend fun announcements(): Result<List<Announcement>> = runCatching { api.announcements().items }

    // ---- 管理员 ----

    suspend fun adminList(
        status: String? = null,
        category: String? = null,
        query: String = "",
        before: Long? = null,
    ): Result<AdminFeedbackListResponse> = withAdmin { api.adminList(it, status, category, query, before = before) }

    suspend fun adminArchive(query: String = ""): Result<List<ArchivedFeedbackItem>> =
        withAdmin { api.adminArchive(it, query = query).items }

    suspend fun adminRestoreArchive(archiveId: Long): Result<FeedbackItem> =
        withAdmin { api.adminRestoreArchive(it, archiveId) }

    suspend fun adminDetail(feedbackId: Long): Result<FeedbackItem> = withAdmin { api.adminDetail(it, feedbackId) }

    suspend fun adminReply(feedbackId: Long, body: String): Result<FeedbackItem> =
        withAdmin { api.adminReply(it, feedbackId, body) }

    suspend fun adminSetStatus(feedbackId: Long, status: FeedbackStatus): Result<Unit> =
        withAdmin { api.adminSetStatus(it, feedbackId, status.wire) }

    suspend fun adminSetPinned(feedbackId: Long, pinned: Boolean): Result<Unit> =
        withAdmin { api.adminSetPinned(it, feedbackId, pinned) }

    suspend fun adminDelete(feedbackId: Long): Result<Unit> = withAdmin { api.adminDelete(it, feedbackId) }

    suspend fun adminAttachment(feedbackId: Long, attachmentId: Long): Result<ByteArray> =
        withAdmin { api.adminAttachment(it, feedbackId, attachmentId) }

    suspend fun adminAnnouncements(): Result<List<Announcement>> = withAdmin { api.adminAnnouncements(it).items }

    suspend fun adminCreateAnnouncement(title: String, body: String, pinned: Boolean): Result<Announcement> =
        withAdmin { api.adminCreateAnnouncement(it, AnnouncementPayload(title.trim(), body.trim(), pinned)) }

    suspend fun adminUpdateAnnouncement(
        id: Long,
        title: String,
        body: String,
        pinned: Boolean,
        published: Boolean,
    ): Result<Announcement> = withAdmin {
        api.adminUpdateAnnouncement(it, id, AnnouncementPayload(title.trim(), body.trim(), pinned, published))
    }

    suspend fun adminDeleteAnnouncement(id: Long): Result<Unit> = withAdmin { api.adminDeleteAnnouncement(it, id) }

    private suspend fun <T> withAdmin(block: suspend (String) -> T): Result<T> = runCatching {
        val token = adminToken()
        require(!token.isNullOrBlank()) { "admin_token_missing" }
        block(token)
    }

    private fun requireToken(publicId: String): String {
        val record = myRecords().firstOrNull { it.publicId == publicId }
        require(record != null && record.token.isNotBlank()) { "feedback_token_missing" }
        return record.token
    }

    private fun saveRecord(record: MyFeedbackRecord) {
        val next = (listOf(record) + myRecords().filterNot { it.publicId == record.publicId })
            .take(MAX_RECORDS)
        SecureTokenStore.put(
            context,
            KEY_MY_FEEDBACK,
            json.encodeToString(ListSerializer(MyFeedbackRecord.serializer()), next),
        )
    }

    private fun updateRecord(record: MyFeedbackRecord) = saveRecord(record)

    private fun removeRecord(publicId: String) {
        val next = myRecords().filterNot { it.publicId == publicId }
        if (next.isEmpty()) {
            SecureTokenStore.remove(context, KEY_MY_FEEDBACK)
        } else {
            SecureTokenStore.put(
                context,
                KEY_MY_FEEDBACK,
                json.encodeToString(ListSerializer(MyFeedbackRecord.serializer()), next),
            )
        }
    }

    /** 与 /v1/diagnostics 同一白名单快照；诊断开关关闭时聚合器本身为空。 */
    private fun diagnosticsSnapshot(): JsonElement {
        val snapshot = DiagnosticsMetrics.snapshot(
            appVersion = BuildConfig.VERSION_NAME,
            sdkMajor = Build.VERSION.SDK_INT,
            abi = DiagnosticsMetrics.primaryAbi(),
            deviceTier = DiagnosticsMetrics.deviceTier(context),
        )
        return json.parseToJsonElement(snapshot.toString())
    }

    companion object {
        private const val KEY_MY_FEEDBACK = "my_feedback_v1"
        private const val MAX_RECORDS = 200

        /** 提交前展示给用户的白名单预览，字段来自同一份快照。 */
        fun previewDiagnostics(context: Context): List<Pair<String, String>> {
            val snapshot = DiagnosticsMetrics.snapshot(
                appVersion = BuildConfig.VERSION_NAME,
                sdkMajor = Build.VERSION.SDK_INT,
                abi = DiagnosticsMetrics.primaryAbi(),
                deviceTier = DiagnosticsMetrics.deviceTier(context),
            )
            val root: JsonObject = runCatching {
                JsonInstant.parseToJsonElement(snapshot.toString()).jsonObject
            }.getOrNull() ?: return emptyList()
            return root.entries.map { (key, value) ->
                key to value.toString().trim('"').take(200)
            }.take(20)
        }

        fun emptyDiagnostics(): JsonElement = JsonObject(emptyMap())
    }
}
