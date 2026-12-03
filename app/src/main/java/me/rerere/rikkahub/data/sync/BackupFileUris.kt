package me.rerere.rikkahub.data.sync

import java.io.File
import java.net.URI

/** Maps managed file references only, never rewrites prompt/persona/message text. */
internal object BackupFileUris {
    fun relativePath(value: String, folders: Set<String>): String? = runCatching {
        val uri = URI(value)
        if (!uri.scheme.equals("file", ignoreCase = true) || !uri.rawAuthority.isNullOrEmpty() || uri.query != null ||
            uri.fragment != null) {
            return null
        }
        val path = uri.path ?: return null
        val marker = "/files/"
        val index = path.lastIndexOf(marker)
        if (index < 0) return null
        val relative = path.substring(index + marker.length)
        val parts = relative.split('/')
        if (parts.size < 2 || parts.first() !in folders ||
            (parts.size > 2 && parts.first() !in setOf("skills", "media_creation")) ||
            parts.any { it.isBlank() || it == "." || it == ".." } ||
            relative.any { it == '\\' || it.isISOControl() }
        ) {
            return null
        }
        relative
    }.getOrNull()

    fun requireStagedCoreAssets(required: Set<String>, staged: Set<String>) {
        require(staged.containsAll(required)) { "设置备份缺少引用的头像或背景文件，请重新导出备份" }
    }

    fun restoreUri(value: String, filesDir: File, folders: Set<String>, staged: Set<String>): String {
        val relative = relativePath(value, folders) ?: return value
        // Rebase only content from this archive. A same-name live file is not proof of identity.
        if (relative !in staged) return value
        val root = filesDir.canonicalFile
        val target = File(root, relative).canonicalFile
        require(target.path.startsWith(root.path + File.separator)) { "备份文件引用超出托管目录" }
        return target.toURI().toASCIIString()
    }
}
