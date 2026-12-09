package me.rerere.rikkahub.data.model

import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

/** 项目任务状态。只有 OPEN/DONE 两态，避免把“取消”误当成完成。 */
@Serializable
enum class ProjectTaskStatus {
    OPEN,
    DONE,
}

/**
 * 项目任务板的一条任务。
 *
 * 目前作为工作区内的可移植 JSON 文档保存，不引入第二套项目数据库；任务归属由 workspaceId
 * 决定，跨项目隔离沿用工作区边界。
 */
@Serializable
data class ProjectTask(
    val id: String = Uuid.random().toString(),
    val title: String,
    val detail: String = "",
    val status: ProjectTaskStatus = ProjectTaskStatus.OPEN,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    fun normalized(): ProjectTask = copy(
        title = title.trim(),
        detail = detail.trim(),
    )
}

/** 工作区内 `.rikkahub/project-tasks.json` 的根文档。 */
@Serializable
data class ProjectTaskBoard(
    val version: Int = 1,
    val tasks: List<ProjectTask> = emptyList(),
) {
    fun normalized(): ProjectTaskBoard = copy(
        tasks = tasks.map { it.normalized() }.filter { it.title.isNotEmpty() },
    )

    fun upsert(task: ProjectTask, now: Long): ProjectTaskBoard {
        val clean = task.normalized()
        require(clean.title.isNotEmpty()) { "Task title must not be blank" }
        val existing = tasks.indexOfFirst { it.id == clean.id }
        val stored = clean.copy(
            updatedAt = now,
            createdAt = if (existing >= 0) tasks[existing].createdAt else clean.createdAt.takeIf { it > 0L } ?: now,
        )
        val next = if (existing >= 0) tasks.toMutableList().also { it[existing] = stored } else tasks + stored
        return copy(tasks = next).normalized()
    }

    fun toggle(id: String, now: Long): ProjectTaskBoard {
        val next = tasks.map { task ->
            if (task.id != id) task
            else task.copy(
                status = if (task.status == ProjectTaskStatus.DONE) ProjectTaskStatus.OPEN else ProjectTaskStatus.DONE,
                updatedAt = now,
            )
        }
        return copy(tasks = next)
    }

    fun remove(id: String): ProjectTaskBoard = copy(tasks = tasks.filterNot { it.id == id })
}
