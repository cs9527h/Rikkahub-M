package me.rerere.rikkahub.ui.pages.feedback

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.rerere.feedback.FeedbackException
import me.rerere.feedback.FeedbackItem
import me.rerere.feedback.FeedbackStatus
import me.rerere.feedback.FeedbackType
import me.rerere.rikkahub.data.feedback.FeedbackRepository

enum class FeedbackTab { ALL, MINE }

data class FeedbackCenterUi(
    val tab: FeedbackTab = FeedbackTab.ALL,
    val items: List<FeedbackItem> = emptyList(),
    val total: Int = 0,
    val page: Int = 0,
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val query: String = "",
    val type: FeedbackType? = null,
    val status: FeedbackStatus? = null,
    val sort: String = "latest",
    val endReached: Boolean = false,
) {
    val isEmpty: Boolean get() = !loading && !refreshing && error == null && items.isEmpty()
}

/** 提交成功后通知列表刷新，避免靠 NavController 回传结果。 */
object FeedbackEvents {
    private val _submitted = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val submitted = _submitted.asSharedFlow()

    fun notifySubmitted() {
        _submitted.tryEmit(Unit)
    }
}

class FeedbackCenterVM(
    val repository: FeedbackRepository,
) : ViewModel() {
    private val _ui = MutableStateFlow(FeedbackCenterUi())
    val ui: StateFlow<FeedbackCenterUi> = _ui.asStateFlow()

    private var searchJob: Job? = null

    init {
        refresh()
        viewModelScope.launch {
            FeedbackEvents.submitted.collect {
                _ui.update { it.copy(tab = FeedbackTab.MINE) }
                refresh()
            }
        }
    }

    fun setTab(tab: FeedbackTab) {
        if (_ui.value.tab == tab) return
        _ui.update { it.copy(tab = tab, items = emptyList(), page = 0, endReached = false) }
        refresh()
    }

    fun setQuery(value: String) {
        _ui.update { it.copy(query = value) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(350) // 输入停顿再请求，避免每敲一个字打一次服务端
            refresh()
        }
    }

    fun setType(type: FeedbackType?) {
        _ui.update { it.copy(type = type) }
        refresh()
    }

    fun setStatus(status: FeedbackStatus?) {
        _ui.update { it.copy(status = status) }
        refresh()
    }

    fun setSort(sort: String) {
        _ui.update { it.copy(sort = sort) }
        refresh()
    }

    fun refresh() {
        val state = _ui.value
        if (state.loading || state.refreshing) return
        _ui.update { it.copy(refreshing = state.items.isNotEmpty(), loading = state.items.isEmpty(), error = null) }
        viewModelScope.launch {
            val result = runCatching { fetch(page = 1) }
            result.onSuccess { page ->
                _ui.update {
                    it.copy(
                        items = page.items,
                        total = page.total,
                        page = 1,
                        loading = false,
                        refreshing = false,
                        endReached = page.items.size < FeedbackRepository.PAGE_SIZE ||
                            page.items.size >= page.total,
                        error = null,
                    )
                }
            }.onFailure { error ->
                _ui.update {
                    it.copy(loading = false, refreshing = false, error = error.userMessage())
                }
            }
        }
    }

    fun loadMore() {
        val state = _ui.value
        if (state.loading || state.refreshing || state.loadingMore || state.endReached) return
        _ui.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            val next = state.page + 1
            runCatching { fetch(page = next) }
                .onSuccess { page ->
                    _ui.update {
                        it.copy(
                            items = it.items + page.items,
                            total = page.total,
                            page = next,
                            loadingMore = false,
                            endReached = page.items.isEmpty() || it.items.size + page.items.size >= page.total,
                        )
                    }
                }
                .onFailure { error ->
                    _ui.update { it.copy(loadingMore = false, error = error.userMessage()) }
                }
        }
    }

    fun markHelpful(no: String) {
        viewModelScope.launch {
            runCatching { repository.markHelpful(no) }.onSuccess {
                _ui.update { state ->
                    state.copy(items = state.items.map { if (it.no == no) it.copy(helpful = it.helpful + 1) else it })
                }
            }
        }
    }

    private suspend fun fetch(page: Int) = with(_ui.value) {
        if (tab == FeedbackTab.MINE) {
            repository.myFeed(page = page, query = query.ifBlank { null }, type = type, status = status)
        } else {
            repository.publicFeed(
                page = page,
                query = query.ifBlank { null },
                type = type,
                status = status,
                sort = sort,
            )
        }
    }
}

internal fun Throwable.userMessage(): String = when (this) {
    is FeedbackException -> message
    else -> message?.takeIf { it.isNotBlank() } ?: "加载失败，请稍后重试"
}
