package me.rerere.rikkahub.data.model

import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

/**
 * 项目成果的一次文本快照。
 *
 * 3.0 先只承诺文本类成果（Markdown、代码、纯文本等）的版本与回滚：快照必须真的写入
 * 工作区 `.rikkahub/artifacts/` 下并有内容哈希，不能只记一个路径冒充“版本”。
 * 二进制成果仍可作为来源文件被登记，但在补齐二进制快照前不提供版本回滚。
 */
@Serializable
data class ProjectArtifactVersion(
    val version: Int,
    val sourcePath: String,
    val snapshotPath: String,
    val sha256: String,
    val sizeBytes: Long,
    val createdAt: Long,
    val note: String = "",
)

/** 项目成果：来源文件 + 可追溯的文本版本链。 */
@Serializable
data class ProjectArtifact(
    val id: String = Uuid.random().toString(),
    val title: String,
    val sourcePath: String,
    /** 可选的来源任务；空串表示手工登记。 */
    val sourceTaskId: String = "",
    val versions: List<ProjectArtifactVersion> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    val latestVersion: ProjectArtifactVersion? get() = versions.maxByOrNull { it.version }

    fun normalized(): ProjectArtifact = copy(
        title = title.trim(),
        sourcePath = sourcePath.trim().removePrefix("/"),
        sourceTaskId = sourceTaskId.trim(),
        versions = versions.sortedBy { it.version },
    )

    fun withVersion(version: ProjectArtifactVersion, now: Long): ProjectArtifact = copy(
        versions = versions + version,
        createdAt = if (createdAt > 0L) createdAt else now,
        updatedAt = now,
    ).normalized()
}

@Serializable
data class ProjectArtifactBoard(
    val version: Int = 1,
    val artifacts: List<ProjectArtifact> = emptyList(),
) {
    fun normalized(): ProjectArtifactBoard = copy(
        artifacts = artifacts.map { it.normalized() }.filter { it.title.isNotEmpty() && it.sourcePath.isNotEmpty() },
    )

    fun upsert(artifact: ProjectArtifact): ProjectArtifactBoard {
        val clean = artifact.normalized()
        require(clean.title.isNotEmpty()) { "Artifact title must not be blank" }
        require(clean.sourcePath.isNotEmpty()) { "Artifact source path must not be blank" }
        val index = artifacts.indexOfFirst { it.id == clean.id }
        val next = if (index >= 0) artifacts.toMutableList().also { it[index] = clean } else artifacts + clean
        return copy(artifacts = next).normalized()
    }

    fun remove(id: String): ProjectArtifactBoard = copy(artifacts = artifacts.filterNot { it.id == id })

    fun find(id: String): ProjectArtifact? = artifacts.firstOrNull { it.id == id }

    fun nextVersion(artifactId: String): Int =
        (find(artifactId)?.versions?.maxOfOrNull { it.version } ?: 0) + 1
}
