package me.rerere.rikkahub.ui.pages.feedback

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.rerere.feedback.FeedbackException
import me.rerere.feedback.FeedbackItem
import me.rerere.feedback.PublicState
import me.rerere.rikkahub.data.feedback.FeedbackRepository

data class FeedbackDetailUi(
    val no: String = "",
    val item: FeedbackItem? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val busy: Boolean = false,
    val message: String? = null,
    val deleted: Boolean = false,
)

class FeedbackDetailVM(
    val repository: FeedbackRepository,
    private val no: String,
) : ViewModel() {
    private val _ui = MutableStateFlow(FeedbackDetailUi(no = no))
    val ui: StateFlow<FeedbackDetailUi> = _ui.asStateFlow()

    init {
        load()
    }

    fun load() {
        _ui.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            runCatching { repository.detail(no) }
                .onSuccess { item -> _ui.update { it.copy(item = item, loading = false) } }
                .onFailure { error ->
                    _ui.update { it.copy(loading = false, error = error.userMessage()) }
                }
        }
    }

    fun addMessage(body: String, onDone: () -> Unit) {
        if (body.isBlank() || _ui.value.busy) return
        _ui.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            runCatching { repository.addMessage(no, body.trim()) }
                .onSuccess {
                    _ui.update { it.copy(busy = false) }
                    onDone()
                    load()
                }
                .onFailure { error -> _ui.update { it.copy(busy = false, error = error.userMessage()) } }
        }
    }

    fun requestPublic() {
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            runCatching { repository.setPublic(no, true) }
                .onSuccess {
                    _ui.update { it.copy(busy = false) }
                    load()
                }
                .onFailure { error -> _ui.update { it.copy(busy = false, error = error.userMessage()) } }
        }
    }

    fun withdrawPublic() {
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            runCatching { repository.setPublic(no, false) }
                .onSuccess {
                    _ui.update { it.copy(busy = false) }
                    load()
                }
                .onFailure { error -> _ui.update { it.copy(busy = false, error = error.userMessage()) } }
        }
    }

    fun report() {
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            runCatching { repository.report(no) }
                .onSuccess {
                    _ui.update { it.copy(busy = false, message = "已提交举报，我们会人工复核") }
                }
                .onFailure { error -> _ui.update { it.copy(busy = false, error = error.userMessage()) } }
        }
    }

    fun markHelpful() {
        viewModelScope.launch {
            runCatching { repository.markHelpful(no) }.onSuccess { load() }
        }
    }

    fun delete(onDone: () -> Unit) {
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            runCatching { repository.delete(no) }
                .onSuccess {
                    _ui.update { it.copy(busy = false, deleted = true) }
                    onDone()
                }
                .onFailure { error ->
                    val message = when (error) {
                        is FeedbackException -> error.message
                        else -> error.message ?: "删除失败"
                    }
                    _ui.update { it.copy(busy = false, error = message) }
                }
        }
    }

    fun consumeMessage() = _ui.update { it.copy(message = null) }

    val canWithdraw: Boolean
        get() = _ui.value.item?.publicStateEnum == PublicState.APPROVED ||
            _ui.value.item?.publicStateEnum == PublicState.PENDING
}
