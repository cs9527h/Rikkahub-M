package me.rerere.rikkahub.ui.pages.extensions.workspace

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.model.GenUiDocument
import me.rerere.rikkahub.data.model.GenUiDocumentCodec
import me.rerere.rikkahub.data.model.GenUiParseResult
import me.rerere.rikkahub.data.repository.WorkspaceRepository

sealed interface GenUiPageState {
    data object Loading : GenUiPageState
    data object Empty : GenUiPageState
    data class Ready(val document: GenUiDocument) : GenUiPageState
    data class Error(val message: String) : GenUiPageState
}

class WorkspaceGenUiVM(
    private val id: String,
    private val repository: WorkspaceRepository,
) : ViewModel() {
    private val _state = MutableStateFlow<GenUiPageState>(GenUiPageState.Loading)
    val state = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        _state.value = GenUiPageState.Loading
        viewModelScope.launch {
            _state.value = try {
                val raw = repository.readText(id, UI_PATH)
                when (val parsed = GenUiDocumentCodec.parse(raw)) {
                    is GenUiParseResult.Success -> GenUiPageState.Ready(parsed.document)
                    is GenUiParseResult.Failure -> GenUiPageState.Error(parsed.reason)
                }
            } catch (error: Exception) {
                if (error.message?.contains("does not exist", ignoreCase = true) == true) {
                    GenUiPageState.Empty
                } else {
                    GenUiPageState.Error(error.message ?: "读取失败")
                }
            }
        }
    }

    companion object {
        const val UI_PATH = ".rikkahub/ui.json"
    }
}
