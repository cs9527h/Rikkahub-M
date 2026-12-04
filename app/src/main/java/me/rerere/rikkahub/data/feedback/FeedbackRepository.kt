package me.rerere.rikkahub.data.feedback

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rerere.feedback.AnnouncementPage
import me.rerere.feedback.DiagnosticsPayload
import me.rerere.feedback.FeedbackClient
import me.rerere.feedback.FeedbackItem
import me.rerere.feedback.FeedbackPage
import me.rerere.feedback.FeedbackPolicy
import me.rerere.feedback.FeedbackStatus
import me.rerere.feedback.FeedbackType
import me.rerere.feedback.FeedbackVisibility
import me.rerere.feedback.ImagePart
import me.rerere.feedback.PublicState
import me.rerere.feedback.RestoreResult
import me.rerere.feedback.SubmitRequest

/**
 * 反馈身份与内容仓库。
 *
 * 凭证是服务端随机发的 `fbk_...`，只存在本机 SharedPreferences（`sharedpref` 已被
 * 云备份规则整体排除），不进聊天上下文、不进日志、不进诊断，也不随应用内备份上传。
 */
class FeedbackRepository(
    private val context: Context,
    private val client: FeedbackClient,
    private val appVersion: String,
) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val credentialMutex = Mutex()

    /** 只有这里能读到凭证；UI 层展示时需要用户显式点「复制」。 */
    fun credential(): String? = prefs.getString(KEY_CREDENTIAL, null)?.takeIf { it.isNotBlank() }

    fun nickname(): String = prefs.getString(KEY_NICKNAME, null).orEmpty()

    fun setNickname(value: String) {
        prefs.edit { putString(KEY_NICKNAME, value.trim().take(24)) }
    }

    fun clearCredential() {
        prefs.edit { remove(KEY_CREDENTIAL) }
    }

    /** 第一次提交前拿一个身份；并发调用只会创建一个，避免产生多份「我的」历史。 */
    suspend fun ensureCredential(): String = credentialMutex.withLock {
        credential() ?: withContext(Dispatchers.IO) {
            val created = client.createSession()
            prefs.edit { putString(KEY_CREDENTIAL, created.credential) }
            created.credential
        }
    }

    /** 用户主动粘贴凭证恢复：只有服务端确认存在才落盘。 */
    suspend fun restoreCredential(text: String): RestoreResult = withContext(Dispatchers.IO) {
        val result = client.restoreSession(text.trim())
        prefs.edit { putString(KEY_CREDENTIAL, text.trim()) }
        result
    }

    suspend fun publicFeed(
        page: Int,
        size: Int = PAGE_SIZE,
        query: String? = null,
        type: FeedbackType? = null,
        status: FeedbackStatus? = null,
        sort: String = "latest",
    ): FeedbackPage = withContext(Dispatchers.IO) {
        client.publicFeed(page, size, query, type, status, sort)
    }

    suspend fun myFeed(
        page: Int,
        size: Int = PAGE_SIZE,
        query: String? = null,
        type: FeedbackType? = null,
        status: FeedbackStatus? = null,
    ): FeedbackPage = withContext(Dispatchers.IO) {
        ensureCredential()
        client.myFeed(page, size, query, type, status)
    }

    suspend fun detail(no: String): FeedbackItem = withContext(Dispatchers.IO) { client.detail(no) }

    suspend fun submit(request: SubmitRequest, onProgress: (Float) -> Unit = {}): FeedbackItem =
        withContext(Dispatchers.IO) {
            ensureCredential()
            client.submit(request, onProgress)
        }

    suspend fun addMessage(no: String, body: String) = withContext(Dispatchers.IO) {
        client.addMessage(no, body)
    }

    suspend fun setPublic(no: String, request: Boolean) = withContext(Dispatchers.IO) {
        client.setPublic(no, request)
    }

    suspend fun delete(no: String) = withContext(Dispatchers.IO) { client.delete(no) }

    suspend fun report(no: String, reason: String = "") = withContext(Dispatchers.IO) {
        client.report(no, reason)
    }

    suspend fun markHelpful(no: String) = withContext(Dispatchers.IO) { client.markHelpful(no) }

    suspend fun announcements(page: Int = 1, size: Int = 20): AnnouncementPage =
        withContext(Dispatchers.IO) { client.announcements(page, size) }

    suspend fun policy(): FeedbackPolicy = withContext(Dispatchers.IO) { client.policy() }

    // ------------------------------------------------------------ 管理（共用 #638 令牌）

    suspend fun adminFeed(
        page: Int,
        size: Int = 20,
        query: String? = null,
        type: FeedbackType? = null,
        status: FeedbackStatus? = null,
        publicState: PublicState? = null,
    ): FeedbackPage = withContext(Dispatchers.IO) {
        client.adminFeed(page, size, query, type, status, publicState)
    }

    suspend fun adminDetail(no: String): FeedbackItem = withContext(Dispatchers.IO) {
        client.adminDetail(no)
    }

    suspend fun adminReply(no: String, body: String, public: Boolean) = withContext(Dispatchers.IO) {
        client.adminReply(no, body, public)
    }

    suspend fun adminStatus(no: String, status: FeedbackStatus, version: String? = null) =
        withContext(Dispatchers.IO) { client.adminStatus(no, status, version) }

    suspend fun adminPublic(no: String, action: String) = withContext(Dispatchers.IO) {
        client.adminPublic(no, action)
    }

    suspend fun adminPin(no: String, pinned: Boolean) = withContext(Dispatchers.IO) {
        client.adminPin(no, pinned)
    }

    suspend fun adminDelete(no: String) = withContext(Dispatchers.IO) { client.adminDelete(no) }

    suspend fun adminExport(sinceDays: Int = 30): String = withContext(Dispatchers.IO) {
        client.adminExport(sinceDays)
    }

    suspend fun adminAnnouncement(
        kind: String,
        title: String,
        body: String,
        version: String? = null,
        pinned: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        client.adminCreateAnnouncement(kind, title, body, version, pinned)
    }

    /** 图片下载：附件接口要求同一枚凭证，所以不用通用图片加载器直接拼 URL。 */
    suspend fun imageBytes(relativeUrl: String): ByteArray = withContext(Dispatchers.IO) {
        client.downloadImage(relativeUrl)
    }

    /**
     * 技术诊断白名单。默认不附带，用户勾选后才构造；内容与「预览」完全一致，
     * 不读聊天、记忆、文件、剪贴板、日志，也不读安装 ID。
     */
    fun diagnosticsPreview(): DiagnosticsPayload = DiagnosticsPayload.preview(
        appVersion = appVersion,
        sdkMajor = Build.VERSION.SDK_INT,
        abi = Build.SUPPORTED_ABIS.firstOrNull { it == "arm64-v8a" || it == "x86_64" || it == "armeabi-v7a" },
        deviceTier = deviceTier(),
    )

    private fun deviceTier(): Int {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 1
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        val gb = info.totalMem / 1024.0 / 1024.0 / 1024.0
        return when {
            gb >= 11 -> 4
            gb >= 7.5 -> 3
            gb >= 5.5 -> 2
            else -> 1
        }
    }

    companion object {
        private const val PREFS = "rm_feedback_identity"
        private const val KEY_CREDENTIAL = "credential"
        private const val KEY_NICKNAME = "nickname"
        const val PAGE_SIZE = 10
        const val MAX_IMAGES = 9

        /** 与 #638 同一台主机，走 nginx 上的 /feedback/ 前缀。 */
        const val SERVER_BASE = "https://8.133.167.195/feedback"
    }
}

/** 提交页的表单状态，纯数据，方便单元测试与进程重建。 */
data class FeedbackDraft(
    val type: FeedbackType = FeedbackType.BUG,
    val title: String = "",
    val description: String = "",
    val contact: String = "",
    val attachDiagnostics: Boolean = false,
    val visibility: FeedbackVisibility = FeedbackVisibility.PRIVATE,
    val images: List<ImagePart> = emptyList(),
) {
    val canSubmit: Boolean
        get() = title.trim().length >= 2 && description.trim().length >= 5 &&
            images.size <= FeedbackRepository.MAX_IMAGES
}
