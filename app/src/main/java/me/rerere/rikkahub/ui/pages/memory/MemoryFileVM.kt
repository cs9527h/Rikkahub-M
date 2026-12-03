package me.rerere.rikkahub.ui.pages.memory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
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
 * [memoryId] 是记忆库的 id（助手 id 或全局记忆库），[path] 为 null 表示新建。
 */
class MemoryFileVM(
    private val memoryId: String,
    path: String?,
    private val memoryRepository: MemoryRepository,
    private val historyMemoryDao: HistoryMemoryDAO,
) : ViewModel() {
    // 工具调用里的路径是模型给的，可能没带开头的斜杠
    private val normalizedPath = path?.let(MemoryFile::normalizePath)

    val state: StateFlow<MemoryFileState> =
        if (normalizedPath == null) {
            flowOf(MemoryFileState.Missing)
        } else {
            memoryRepository.observeFile(memoryId, normalizedPath).map { file ->
                file?.let(MemoryFileState::Loaded) ?: MemoryFileState.Missing
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, MemoryFileState.Loading)

    suspend fun sourceExcerpt(source: MemoryHistorySource): String? {
        val jobId = source.jobId ?: return null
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
    fun create(path: String, content: String, onResult: (MemoryWriteResult) -> Unit) {
        viewModelScope.launch {
            onResult(memoryRepository.writeFile(memoryId, path, content, MemoryRepository.NEW_FILE_VERSION))
        }
    }

    fun save(content: String, onResult: (MemoryWriteResult) -> Unit) {
        val path = normalizedPath ?: return
        viewModelScope.launch {
            onResult(memoryRepository.writeFile(memoryId, path, content))
        }
    }

    fun setOutdated(file: MemoryFile, onResult: (MemoryWriteResult) -> Unit) {
        viewModelScope.launch {
            onResult(memoryRepository.writeFile(memoryId, file.path, file.contentWithOutdated(!file.isOutdated), file.version))
        }
    }

    /** 用户确认这条记忆仍然有效：写入确认日期，其他内容不动。 */
    fun confirm(file: MemoryFile, onResult: (MemoryWriteResult) -> Unit) {
        viewModelScope.launch {
            onResult(
                memoryRepository.writeFile(
                    memoryId,
                    file.path,
                    file.contentWithConfirmed(LocalDate.now()),
                    file.version,
                )
            )
        }
    }

    fun delete(onDeleted: () -> Unit) {
        val path = normalizedPath ?: return
        viewModelScope.launch {
            memoryRepository.deleteFile(memoryId, path)
            onDeleted()
        }
    }
}
