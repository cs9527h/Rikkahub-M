package me.rerere.rikkahub.data.repository

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import me.rerere.rikkahub.data.model.ProjectTaskBoard
import me.rerere.rikkahub.utils.JsonInstant

/**
 * 项目任务板的唯一持久化入口。
 *
 * 数据放在工作区文件里，跟着工作区一起备份/迁移；不新建 Room 表，避免 2.x 数据迁移
 * 与“项目”概念在 3.0 初期就分裂成两套模型。
 */
class ProjectTaskRepository(
    private val workspaceRepository: WorkspaceRepository,
) {
    suspend fun load(workspaceId: String): ProjectTaskBoard {
        val raw = runCatching { workspaceRepository.readText(workspaceId, TASKS_PATH) }
            .getOrElse { error ->
                // 新工作区还没有任务文件；只有“文件不存在”可以当空板，其余错误继续上抛。
                if (error.message?.contains("File does not exist", ignoreCase = true) == true) {
                    return ProjectTaskBoard()
                }
                throw error
            }
        if (raw.isBlank()) return ProjectTaskBoard()
        return JsonInstant.decodeFromString<ProjectTaskBoard>(raw).normalized()
    }

    suspend fun save(workspaceId: String, board: ProjectTaskBoard) {
        val normalized = board.normalized()
        workspaceRepository.writeText(
            id = workspaceId,
            path = TASKS_PATH,
            text = JsonInstant.encodeToString(normalized),
            overwrite = true,
        )
    }

    companion object {
        const val TASKS_PATH = ".rikkahub/project-tasks.json"
    }
}
