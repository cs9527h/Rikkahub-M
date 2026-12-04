package me.rerere.rikkahub.ui.pages.admin

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.rerere.feedback.AdminTelemetryClient
import me.rerere.feedback.DiagnosticsReport
import me.rerere.feedback.FeedbackItem
import me.rerere.feedback.FeedbackStatus
import me.rerere.feedback.PublicState
import me.rerere.feedback.TelemetryStats
import me.rerere.rikkahub.data.feedback.FeedbackRepository
import me.rerere.rikkahub.utils.DeveloperOptions

enum class AdminTab { STATS, DIAGNOSTICS, FEEDBACK }

data class AdminUi(
    val token: String = "",
    val authorized: Boolean = false,
    val checking: Boolean = false,
    val authError: String? = null,
    val tab: AdminTab = AdminTab.FEEDBACK,
    val stats: TelemetryStats? = null,
    val report: DiagnosticsReport? = null,
    val feedback: List<FeedbackItem> = emptyList(),
    val total: Int = 0,
    val page: Int = 1,
    val loading: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val selected: FeedbackItem? = null,
    val selectedLoading: Boolean = false,
    val pendingPublic: Int = 0,
    val exportText: String? = null,
)

/**
 * 统一管理员后台：一次输入 #638 已有的管理员令牌，三个模块共用授权状态。
 * 令牌只放 SharedPreferences（已被云备份排除），不进日志、不进诊断、不进模型上下文。
 */
class AdminConsoleVM(
    private val context: Context,
    private val repository: FeedbackRepository,
    private val telemetry: AdminTelemetryClient,
) : ViewModel() {
    private val _ui = MutableStateFlow(AdminUi(token = DeveloperOptions.adminToken(context).orEmpty()))
    val ui: StateFlow<AdminUi> = _ui.asStateFlow()

    init {
        val saved = DeveloperOptions.adminToken(context)
        if (!saved.isNullOrBlank()) authorize(saved, persist = false)
    }

    fun setTokenInput(value: String) = _ui.update { it.copy(token = value.trim()) }

    fun authorize(input: String = _ui.value.token, persist: Boolean = true) {
        val token = input.trim()
        if (token.isBlank() || _ui.value.checking) return
        _ui.update { it.copy(checking = true, authError = null, token = token) }
        viewModelScope.launch {
            runCatching { telemetry.stats() }
                .onSuccess { stats ->
                    if (persist) DeveloperOptions.setAdminToken(context, token)
                    _ui.update {
                        it.copy(
                            authorized = true,
                            checking = false,
                            token = token,
                            stats = stats,
                            pendingPublic = 0,
                        )
                    }
                    loadFeedback(reset = true)
                }
                .onFailure { error ->
                    _ui.update {
                        it.copy(
                            checking = false,
                            authorized = false,
                            authError = error.message ?: "令牌验证失败",
                        )
                    }
                }
        }
    }

    fun logout() {
        DeveloperOptions.clearAdminToken(context)
        _ui.update {
            it.copy(
                authorized = false,
                token = "",
                stats = null,
                report = null,
                feedback = emptyList(),
                selected = null,
                exportText = null,
            )
        }
    }

    fun setTab(tab: AdminTab) {
        if (_ui.value.tab == tab) return
        _ui.update { it.copy(tab = tab) }
        when (tab) {
            AdminTab.STATS -> if (_ui.value.stats == null) loadStats()
            AdminTab.DIAGNOSTICS -> if (_ui.value.report == null) loadReport()
            AdminTab.FEEDBACK -> if (_ui.value.feedback.isEmpty()) loadFeedback(reset = true)
        }
    }

    fun loadStats() {
        viewModelScope.launch {
            runCatching { telemetry.stats() }
                .onSuccess { stats -> _ui.update { it.copy(stats = stats) } }
                .onFailure { error -> _ui.update { it.copy(error = error.message) } }
        }
    }

    fun loadReport() {
        viewModelScope.launch {
            runCatching { telemetry.diagnostics() }
                .onSuccess { report -> _ui.update { it.copy(report = report) } }
                .onFailure { error ->
                    val message = error.message ?: "诊断报告加载失败"
                    _ui.update { it.copy(error = message) }
                }
        }
    }

    fun loadFeedback(reset: Boolean = false) {
        if (_ui.value.loading) return
        val page = if (reset) 1 else _ui.value.page
        _ui.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            runCatching { repository.adminFeed(page = page, size = 20) }
                .onSuccess { result ->
                    _ui.update {
                        it.copy(
                            feedback = if (reset) result.items else it.feedback + result.items,
                            total = result.total,
                            page = page,
                            loading = false,
                        )
                    }
                }
                .onFailure { error -> _ui.update { it.copy(loading = false, error = error.message) } }
        }
    }

    fun nextPage() {
        if (_ui.value.feedback.size >= _ui.value.total) return
        _ui.update { it.copy(page = it.page + 1) }
        loadFeedback()
    }

    fun open(no: String) {
        _ui.update { it.copy(selectedLoading = true) }
        viewModelScope.launch {
            runCatching { repository.adminDetail(no) }
                .onSuccess { item -> _ui.update { it.copy(selected = item, selectedLoading = false) } }
                .onFailure { error ->
                    _ui.update { it.copy(selectedLoading = false, error = error.message) }
                }
        }
    }

    fun closeDetail() = _ui.update { it.copy(selected = null) }

    fun reply(body: String, public: Boolean) {
        val no = _ui.value.selected?.no ?: return
        viewModelScope.launch {
            runCatching { repository.adminReply(no, body, public) }
                .onSuccess {
                    _ui.update { it.copy(message = "已回复") }
                    open(no)
                    loadFeedback(reset = true)
                }
                .onFailure { error -> _ui.update { it.copy(error = error.message) } }
        }
    }

    fun setStatus(status: FeedbackStatus, version: String? = null) {
        val no = _ui.value.selected?.no ?: return
        viewModelScope.launch {
            runCatching { repository.adminStatus(no, status, version) }
                .onSuccess {
                    _ui.update { it.copy(message = "状态已更新") }
                    open(no)
                    loadFeedback(reset = true)
                }
                .onFailure { error -> _ui.update { it.copy(error = error.message) } }
        }
    }

    fun setPublic(action: String) {
        val no = _ui.value.selected?.no ?: return
        viewModelScope.launch {
            runCatching { repository.adminPublic(no, action) }
                .onSuccess {
                    _ui.update { it.copy(message = "公开状态已更新") }
                    open(no)
                    loadFeedback(reset = true)
                }
                .onFailure { error -> _ui.update { it.copy(error = error.message) } }
        }
    }

    fun togglePin() {
        val item = _ui.value.selected ?: return
        viewModelScope.launch {
            runCatching { repository.adminPin(item.no, !item.pinned) }
                .onSuccess {
                    open(item.no)
                    loadFeedback(reset = true)
                }
                .onFailure { error -> _ui.update { it.copy(error = error.message) } }
        }
    }

    fun delete(no: String) {
        viewModelScope.launch {
            runCatching { repository.adminDelete(no) }
                .onSuccess {
                    _ui.update { it.copy(selected = null, message = "已删除") }
                    loadFeedback(reset = true)
                }
                .onFailure { error -> _ui.update { it.copy(error = error.message) } }
        }
    }

    fun publishAnnouncement(kind: String, title: String, body: String, version: String?, pinned: Boolean) {
        viewModelScope.launch {
            runCatching { repository.adminAnnouncement(kind, title, body, version, pinned) }
                .onSuccess { _ui.update { it.copy(message = "公告已发布") } }
                .onFailure { error -> _ui.update { it.copy(error = error.message) } }
        }
    }

    /** 导出给 AI 用的脱敏数据：只含类型/状态/标题/正文/指标，无联系方式、无图片、无凭证。 */
    fun export() {
        viewModelScope.launch {
            runCatching { repository.adminExport(30) }
                .onSuccess { text -> _ui.update { it.copy(exportText = text) } }
                .onFailure { error -> _ui.update { it.copy(error = error.message) } }
        }
    }

    fun clearExport() = _ui.update { it.copy(exportText = null) }

    fun consumeMessage() = _ui.update { it.copy(message = null, error = null) }

    fun pendingBadge(): Int = _ui.value.feedback.count { it.publicStateEnum == PublicState.PENDING }
}
