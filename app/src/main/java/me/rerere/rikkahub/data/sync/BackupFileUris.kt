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

    /**
     * 一条托管文件引用在恢复后的落点。跨设备恢复的核心判定只在这里做一次，
     * 用纯字符串与规范路径比较，不读盘：包里带了哪些文件由调用方传入。
     */
    sealed interface RestoredReference {
        val value: String

        /** 不在本应用托管目录里：http/content/data 引用，或者只是正文里相同的文字。原样保留。 */
        data class NotManaged(override val value: String) : RestoredReference

        /** 已经指向目标设备自己的 filesDir，属于本机引用，不需要改写。 */
        data class OnThisDevice(override val value: String) : RestoredReference

        /** 备份包里带着这份文件，改写成目标设备的托管路径。 */
        data class Relocated(override val value: String) : RestoredReference

        /**
         * 备份包里没有这份文件，目标设备上也没有：原样保留。
         * 目标机上恰好有同名同路径的文件也不算证据，不能把引用绑过去。
         */
        data class MissingFromArchive(override val value: String) : RestoredReference
    }

    fun restoreReference(
        value: String,
        filesDir: File,
        folders: Set<String>,
        staged: Set<String>,
    ): RestoredReference {
        val relative = relativePath(value, folders) ?: return RestoredReference.NotManaged(value)
        val root = runCatching { filesDir.canonicalFile }.getOrNull()
            ?: return RestoredReference.NotManaged(value)
        val target = runCatching { File(root, relative).canonicalFile }.getOrNull()
            ?: return RestoredReference.MissingFromArchive(value)
        if (target.path.startsWith(root.path + File.separator) &&
            runCatching { URI(value).path?.let { File(it).canonicalPath } }.getOrNull() == target.path
        ) {
            return RestoredReference.OnThisDevice(value)
        }
        // Rebase only content from this archive. A same-name live file is not proof of identity.
        if (relative !in staged) return RestoredReference.MissingFromArchive(value)
        require(target.path.startsWith(root.path + File.separator)) { "备份文件引用超出托管目录" }
        return RestoredReference.Relocated(target.toURI().toASCIIString())
    }

    /** 恢复后写回设置的引用字符串：只有 [RestoredReference.Relocated] 会换成目标设备路径。 */
    fun restoreUri(value: String, filesDir: File, folders: Set<String>, staged: Set<String>): String =
        restoreReference(value, filesDir, folders, staged).value
}
