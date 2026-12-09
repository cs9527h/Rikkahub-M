package me.rerere.rikkahub.ui.pages.extensions.workspace

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.model.ProjectTask
import me.rerere.rikkahub.data.model.ProjectTaskBoard
import me.rerere.rikkahub.data.repository.ProjectTaskRepository

data class ProjectTaskBoardState(
    val loading: Boolean = true,
    val saving: Boolean = false,
    val board: ProjectTaskBoard = ProjectTaskBoard(),
    val error: String? = null,
)

class ProjectTaskBoardVM(
    private val workspaceId: String,
    private val repository: ProjectTaskRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(ProjectTaskBoardState())
    val state = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val board = repository.load(workspaceId)
                _state.update { it.copy(loading = false, board = board) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: "读取项目任务失败") }
            }
        }
    }

    fun add(title: String, detail: String) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        val now = System.currentTimeMillis()
        val board = _state.value.board.upsert(
            ProjectTask(title = cleanTitle, detail = detail, createdAt = now, updatedAt = now),
            now = now,
        )
        persist(board)
    }

    fun toggle(id: String) = persist(_state.value.board.toggle(id, System.currentTimeMillis()))

    fun delete(id: String) = persist(_state.value.board.remove(id))

    private fun persist(board: ProjectTaskBoard) {
        _state.update { it.copy(board = board, saving = true, error = null) }
        viewModelScope.launch {
            try {
                repository.save(workspaceId, board)
                _state.update { it.copy(saving = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        saving = false,
                        error = e.message ?: "保存项目任务失败",
                    )
                }
            }
        }
    }
}
