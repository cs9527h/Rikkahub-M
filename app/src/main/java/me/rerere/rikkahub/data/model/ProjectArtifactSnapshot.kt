package me.rerere.rikkahub.data.model

import java.security.MessageDigest

/** 成果快照的纯计算部分，便于 JVM 单测覆盖路径与哈希，不依赖 Android/工作区后端。 */
object ProjectArtifactSnapshot {
    private val safeSegment = Regex("[^A-Za-z0-9._-]")

    fun isSafeSourcePath(path: String): Boolean {
        val clean = path.trim().removePrefix("/")
        if (clean.isBlank() || clean.contains('\\')) return false
        val segments = clean.split('/')
        return segments.none { it.isBlank() || it == "." || it == ".." }
    }

    fun normalizedSourcePath(path: String): String = path.trim().removePrefix("/")

    fun snapshotPath(artifactId: String, version: Int, sourcePath: String): String {
        val id = artifactId.replace(safeSegment, "_").replace("..", "_").trim('.').take(64).ifBlank { "artifact" }
        val filename = sourcePath.substringAfterLast('/').substringBeforeLast('.', "")
            .ifBlank { "snapshot" }
            .replace(safeSegment, "_")
            .take(48)
        val extension = sourcePath.substringAfterLast('/', "").substringAfterLast('.', "")
            .takeIf { it.isNotBlank() && it.length <= 8 && it.all(Char::isLetterOrDigit) }
            ?.let { ".$it" } ?: ".txt"
        return ".rikkahub/artifacts/$id/v$version-$filename$extension"
    }

    fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    fun sizeBytes(text: String): Long = text.toByteArray(Charsets.UTF_8).size.toLong()
}
