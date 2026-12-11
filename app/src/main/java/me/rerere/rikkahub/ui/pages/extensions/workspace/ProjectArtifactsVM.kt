package me.rerere.rikkahub.ui.pages.extensions.workspace

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.model.ProjectArtifactBoard
import me.rerere.rikkahub.data.model.ProjectTask
import me.rerere.rikkahub.data.repository.ProjectArtifactRepository
import me.rerere.rikkahub.data.repository.ProjectTaskRepository

data class ArtifactPreview(
    val artifactId: String,
    val title: String,
    val version: Int,
    val text: String,
)

data class ProjectArtifactsState(
    val loading: Boolean = true,
    val saving: Boolean = false,
    val board: ProjectArtifactBoard = ProjectArtifactBoard(),
    val tasks: List<ProjectTask> = emptyList(),
    val error: String? = null,
    val preview: ArtifactPreview? = null,
    val previewLoading: Boolean = false,
)

class ProjectArtifactsVM(
    private val workspaceId: String,
    private val repository: ProjectArtifactRepository,
    private val taskRepository: ProjectTaskRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(ProjectArtifactsState())
    val state = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val board = repository.load(workspaceId)
                val tasks = runCatching { taskRepository.load(workspaceId).tasks }.getOrDefault(emptyList())
                _state.update { it.copy(loading = false, board = board, tasks = tasks) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: "读取项目成果失败") }
            }
        }
    }

    fun create(title: String, sourcePath: String, sourceTaskId: String = "") {
        viewModelScope.launch {
            _state.update { it.copy(saving = true, error = null) }
            try {
                val board = repository.create(workspaceId, title, sourcePath, sourceTaskId)
                _state.update { it.copy(saving = false, board = board) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = e.message ?: "登记成果失败") }
            }
        }
    }

    fun createVersion(artifactId: String) {
        viewModelScope.launch {
            _state.update { it.copy(saving = true, error = null) }
            try {
                val board = repository.createVersion(workspaceId, artifactId)
                _state.update { it.copy(saving = false, board = board) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = e.message ?: "创建成果版本失败") }
            }
        }
    }

    fun restoreVersion(artifactId: String, version: Int) {
        viewModelScope.launch {
            _state.update { it.copy(saving = true, error = null) }
            try {
                val board = repository.restoreVersion(workspaceId, artifactId, version)
                _state.update { it.copy(saving = false, board = board) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = e.message ?: "回滚成果版本失败") }
            }
        }
    }

    fun delete(artifactId: String) {
        viewModelScope.launch {
            _state.update { it.copy(saving = true, error = null) }
            try {
                val board = repository.remove(workspaceId, artifactId)
                _state.update { it.copy(saving = false, board = board) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = e.message ?: "删除成果失败") }
            }
        }
    }

    fun preview(artifactId: String, version: Int?) {
        viewModelScope.launch {
            _state.update { it.copy(previewLoading = true, error = null) }
            try {
                val artifact = _state.value.board.find(artifactId) ?: error("成果不存在")
                val target = version ?: artifact.latestVersion?.version ?: error("成果还没有版本")
                val text = repository.readVersion(workspaceId, artifactId, target)
                _state.update {
                    it.copy(
                        previewLoading = false,
                        preview = ArtifactPreview(artifactId, artifact.title, target, text),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(previewLoading = false, error = e.message ?: "读取成果快照失败") }
            }
        }
    }

    fun dismissPreview() = _state.update { it.copy(preview = null) }
}
