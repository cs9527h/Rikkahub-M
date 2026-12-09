package me.rerere.rikkahub.data.repository

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import me.rerere.rikkahub.data.model.ProjectArtifact
import me.rerere.rikkahub.data.model.ProjectArtifactBoard
import me.rerere.rikkahub.data.model.ProjectArtifactSnapshot
import me.rerere.rikkahub.data.model.ProjectArtifactVersion
import me.rerere.rikkahub.utils.JsonInstant

/**
 * 项目成果与文本版本链。
 *
 * 版本不是“改个时间戳”：每次登记都会把来源文本复制到 `.rikkahub/artifacts/` 并记录
 * SHA-256、大小和来源路径；预览读的是快照，不是当前文件，因此历史版本可复现。
 */
/** 成果仓库只依赖这一组文本读写，便于 JVM 单测注入内存实现。 */
interface ProjectArtifactStorage {
    suspend fun readText(workspaceId: String, path: String): String
    suspend fun writeText(workspaceId: String, path: String, text: String, overwrite: Boolean)
}

class WorkspaceProjectArtifactStorage(
    private val workspaceRepository: WorkspaceRepository,
) : ProjectArtifactStorage {
    override suspend fun readText(workspaceId: String, path: String): String =
        workspaceRepository.readText(workspaceId, path)

    override suspend fun writeText(workspaceId: String, path: String, text: String, overwrite: Boolean) {
        workspaceRepository.writeText(workspaceId, path, text, overwrite)
    }
}

class ProjectArtifactRepository(
    private val storage: ProjectArtifactStorage,
) {
    suspend fun load(workspaceId: String): ProjectArtifactBoard {
        val raw = runCatching { storage.readText(workspaceId, BOARD_PATH) }
            .getOrElse { error ->
                if (error.message?.contains("File does not exist", ignoreCase = true) == true) {
                    return ProjectArtifactBoard()
                }
                throw error
            }
        if (raw.isBlank()) return ProjectArtifactBoard()
        return JsonInstant.decodeFromString<ProjectArtifactBoard>(raw).normalized()
    }

    suspend fun create(
        workspaceId: String,
        title: String,
        sourcePath: String,
        sourceTaskId: String = "",
    ): ProjectArtifactBoard {
        val cleanTitle = title.trim()
        require(cleanTitle.isNotEmpty()) { "成果标题不能为空" }
        val source = ProjectArtifactSnapshot.normalizedSourcePath(sourcePath)
        require(ProjectArtifactSnapshot.isSafeSourcePath(source)) { "成果路径必须是工作区内的相对路径，且不能包含 .." }
        require(isTextArtifact(source)) { "当前只支持文本成果快照（md/txt/代码/json/csv 等）；二进制成果暂不提供版本回滚" }

        val text = storage.readText(workspaceId, source)
        val now = System.currentTimeMillis()
        val artifact = ProjectArtifact(
            title = cleanTitle,
            sourcePath = source,
            sourceTaskId = sourceTaskId.trim(),
        )
        val version = snapshot(workspaceId, artifact, versionNumber = 1, sourcePath = source, text = text, now = now)
        val board = load(workspaceId).upsert(artifact.withVersion(version, now))
        save(workspaceId, board)
        return board
    }

    suspend fun createVersion(workspaceId: String, artifactId: String): ProjectArtifactBoard {
        val board = load(workspaceId)
        val artifact = board.find(artifactId) ?: error("成果不存在：$artifactId")
        val source = artifact.sourcePath
        require(isTextArtifact(source)) { "当前只支持文本成果快照" }
        val text = storage.readText(workspaceId, source)
        val now = System.currentTimeMillis()
        val version = snapshot(
            workspaceId = workspaceId,
            artifact = artifact,
            versionNumber = board.nextVersion(artifactId),
            sourcePath = source,
            text = text,
            now = now,
        )
        val updated = board.upsert(artifact.withVersion(version, now))
        save(workspaceId, updated)
        return updated
    }

    suspend fun readVersion(workspaceId: String, artifactId: String, version: Int): String {
        val artifact = load(workspaceId).find(artifactId) ?: error("成果不存在：$artifactId")
        val entry = artifact.versions.firstOrNull { it.version == version } ?: error("版本不存在：v$version")
        return readSnapshot(workspaceId, entry)
    }

    private suspend fun readSnapshot(workspaceId: String, entry: ProjectArtifactVersion): String {
        val text = storage.readText(workspaceId, entry.snapshotPath)
        check(ProjectArtifactSnapshot.sha256(text) == entry.sha256) { "快照校验失败：内容与登记的 SHA-256 不一致" }
        return text
    }

    /**
     * 回滚文本成果到指定版本。
     *
     * 安全策略：如果当前源文件内容已经不是最新登记版本（用户手工改过），先把当前内容
     * 登记成一个新版本，再写入目标快照；最终把回滚后的内容也登记为新版本。
     * 因此回滚不会静默覆盖用户编辑，历史链始终可追。
     */
    suspend fun restoreVersion(workspaceId: String, artifactId: String, version: Int): ProjectArtifactBoard {
        var board = load(workspaceId)
        var artifact = board.find(artifactId) ?: error("成果不存在：$artifactId")
        val target = artifact.versions.firstOrNull { it.version == version } ?: error("版本不存在：v$version")
        val restoredText = readSnapshot(workspaceId, target)
        val now = System.currentTimeMillis()
        val currentText = runCatching { storage.readText(workspaceId, artifact.sourcePath) }.getOrNull()
        val latest = artifact.versions.maxByOrNull { it.version }
        if (currentText != null && latest != null && ProjectArtifactSnapshot.sha256(currentText) != latest.sha256) {
            val preserved = snapshot(
                workspaceId = workspaceId,
                artifact = artifact,
                versionNumber = board.nextVersion(artifactId),
                sourcePath = artifact.sourcePath,
                text = currentText,
                now = now,
            )
            board = board.upsert(artifact.withVersion(preserved, now))
            artifact = board.find(artifactId) ?: artifact
        }
        storage.writeText(workspaceId, artifact.sourcePath, restoredText, overwrite = true)
        val restored = snapshot(
            workspaceId = workspaceId,
            artifact = artifact,
            versionNumber = board.nextVersion(artifactId),
            sourcePath = artifact.sourcePath,
            text = restoredText,
            now = now,
        )
        board = board.upsert(artifact.withVersion(restored, now))
        save(workspaceId, board)
        return board
    }

    suspend fun remove(workspaceId: String, artifactId: String): ProjectArtifactBoard {
        val board = load(workspaceId).remove(artifactId)
        save(workspaceId, board)
        return board
    }

    private suspend fun snapshot(
        workspaceId: String,
        artifact: ProjectArtifact,
        versionNumber: Int,
        sourcePath: String,
        text: String,
        now: Long,
    ): ProjectArtifactVersion {
        val snapshotPath = ProjectArtifactSnapshot.snapshotPath(artifact.id, versionNumber, sourcePath)
        storage.writeText(workspaceId, snapshotPath, text, overwrite = true)
        return ProjectArtifactVersion(
            version = versionNumber,
            sourcePath = sourcePath,
            snapshotPath = snapshotPath,
            sha256 = ProjectArtifactSnapshot.sha256(text),
            sizeBytes = ProjectArtifactSnapshot.sizeBytes(text),
            createdAt = now,
        )
    }

    private suspend fun save(workspaceId: String, board: ProjectArtifactBoard) {
        storage.writeText(
            workspaceId = workspaceId,
            path = BOARD_PATH,
            text = JsonInstant.encodeToString(board.normalized()),
            overwrite = true,
        )
    }

    private fun isTextArtifact(path: String): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase()
        return ext in TEXT_EXTENSIONS
    }

    companion object {
        const val BOARD_PATH = ".rikkahub/project-artifacts.json"
        val TEXT_EXTENSIONS = setOf(
            "md", "markdown", "txt", "text", "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx",
            "json", "jsonl", "csv", "tsv", "xml", "html", "htm", "css", "scss", "yaml", "yml",
            "toml", "ini", "properties", "gradle", "sql", "sh", "bash", "rst", "tex", "log",
        )
    }
}
