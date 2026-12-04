package me.rerere.rikkahub.ui.pages.memory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.ai.memory.MemoryScopes
import me.rerere.rikkahub.data.db.dao.HistoryMemoryDAO
import me.rerere.rikkahub.data.model.MemoryHistorySource
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.MemoryWriteResult
import java.time.LocalDate

sealed interface MemoryFileState {
    data object Loading : MemoryFileState

    /** 文件不存在：路径不合法，或者已经被删掉 */
    data object Missing : MemoryFileState

    data class Loaded(val file: MemoryFile) : MemoryFileState
}

/**
 * 单个记忆文件的查看与编辑。
 *
 * [memoryId] 是助手、全局或明确授权的项目库，[path] 为 null 表示新建。
 */
internal class MemoryFileVM(
    private val memoryId: String,
    path: String?,
    private val memoryRepository: MemoryRepository,
    private val historyMemoryDao: HistoryMemoryDAO,
    private val projectAssistantId: String? = null,
    private val projectAccess: ProjectMemoryAccess? = null,
) : ViewModel() {
    // 工具调用里的路径是模型给的，可能没带开头的斜杠
    private val normalizedPath = path?.let(MemoryFile::normalizePath)

    private val projectRoute = projectAssistantId != null || memoryId.startsWith(MemoryScopes.PROJECT_PREFIX)
    private val access = when {
        !projectRoute -> flowOf(true)
        projectAssistantId != null && projectAccess != null ->
            projectAccess.observeAccess(memoryId, projectAssistantId)
        else -> flowOf(false)
    }

    val canOpen: StateFlow<Boolean?> =
        access.map<Boolean, Boolean?> { it }
            .stateIn(viewModelScope, SharingStarted.Eagerly, if (projectRoute) null else true)

    val state: StateFlow<MemoryFileState> = canOpen.flatMapLatest { allowed ->
        if (allowed != true || normalizedPath == null) {
            flowOf(MemoryFileState.Missing)
        } else {
            memoryRepository.observeFile(memoryId, normalizedPath).map { file ->
                file?.let(MemoryFileState::Loaded) ?: MemoryFileState.Missing
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, MemoryFileState.Loading)

    private suspend fun canAccessNow(): Boolean =
        !projectRoute || (
            projectAssistantId != null && projectAccess?.canAccess(memoryId, projectAssistantId) == true
        )

    private fun runWrite(
        onResult: (MemoryWriteResult) -> Unit,
        operation: suspend () -> MemoryWriteResult,
    ) {
        viewModelScope.launch {
            onResult(
                if (canAccessNow()) operation()
                else MemoryWriteResult.Rejected(PROJECT_MEMORY_UNAVAILABLE),
            )
        }
    }

    suspend fun sourceExcerpt(source: MemoryHistorySource): String? {
        val jobId = source.jobId ?: return null
        if (!canAccessNow()) return null
        return try {
            historyMemoryDao.savedEvidence(
                scope = memoryId,
                jobId = jobId,
                conversationId = source.conversationId.toString(),
                messageId = source.messageId.toString(),
                time = source.time,
            ).singleOrNull()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Source previews are optional. Never write the excerpt or DB error to logs.
            null
        }
    }

    /** 新建文件，路径已被占用时返回 [MemoryWriteResult.Conflict] */
    fun create(path: String, content: String, onResult: (MemoryWriteResult) -> Unit) = runWrite(onResult) {
        memoryRepository.writeFile(memoryId, path, content, MemoryRepository.NEW_FILE_VERSION)
    }

    fun save(content: String, editedVersion: String? = null, onResult: (MemoryWriteResult) -> Unit) {
        val path = normalizedPath ?: return
        runWrite(onResult) {
            if (projectRoute && editedVersion == null) MemoryWriteResult.Conflict(null)
            else memoryRepository.writeFile(
                memoryId, path, content, editedVersion.takeIf { projectRoute },
            )
        }
    }

    fun setOutdated(file: MemoryFile, onResult: (MemoryWriteResult) -> Unit) = runWrite(onResult) {
        memoryRepository.writeFile(memoryId, file.path, file.contentWithOutdated(!file.isOutdated), file.version)
    }

    /** 用户确认这条记忆仍然有效：写入确认日期，其他内容不动。 */
    fun confirm(file: MemoryFile, onResult: (MemoryWriteResult) -> Unit) = runWrite(onResult) {
        memoryRepository.writeFile(memoryId, file.path, file.contentWithConfirmed(LocalDate.now()), file.version)
    }

    fun delete(onResult: (MemoryWriteResult) -> Unit) {
        val path = normalizedPath ?: return
        runWrite(onResult) { memoryRepository.deleteFile(memoryId, path) }
    }
}
