package me.rerere.rikkahub.ui.pages.setting

import me.rerere.rikkahub.data.db.entity.ManagedFileEntity
import me.rerere.rikkahub.data.files.AttachmentReferenceSnapshot
import me.rerere.rikkahub.data.files.CatalogAssistantFilter
import me.rerere.rikkahub.data.files.CatalogFile
import me.rerere.rikkahub.data.files.FileFolders
import me.rerere.rikkahub.data.files.ManagedFileType
import me.rerere.rikkahub.data.files.filterCatalog
import me.rerere.rikkahub.data.files.planAttachmentCleanup

internal enum class FileManagerSort { NEWEST, OLDEST, LARGEST, NAME }

internal data class FileCatalogFilters(
    val storageArea: String,
    val type: ManagedFileType?,
    val ownerKey: String,
    val query: String,
    val sort: FileManagerSort,
    val removedPaths: Set<String>,
) {
    fun select(
        files: List<CatalogFile>,
        avatarOwners: Map<String, Set<String>>,
        assistantNames: Map<String, String>,
    ): FileCatalogSelection {
        val areaFiles = storageAreaFiles(files, storageArea, avatarOwners.keys)
        val visible = visibleFiles(areaFiles, avatarOwners)
        val ownerIds = assistantNames.keys.toMutableSet()
        areaFiles.forEach { ownerIds.addAll(it.assistantIds) }
        return FileCatalogSelection(
            visible = visible,
            sizeBytes = managedFilesSize(visible),
            areaCount = areaFiles.size,
            ownerIds = ownerIds.sortedWith(compareBy<String> { assistantNames[it].orEmpty() }.thenBy { it }),
            incompleteOwnership = areaFiles.any { !it.ownershipComplete },
        )
    }

    fun visibleFiles(files: List<CatalogFile>, avatarOwners: Map<String, Set<String>>): List<CatalogFile> {
        val matching = if (storageArea == STORAGE_AREA_AVATARS) {
            filterAvatarFiles(files, avatarOwners, type, ownerKey, query, sort)
        } else {
            val owner = when {
                ownerKey == "unassigned" -> CatalogAssistantFilter.Unassigned
                ownerKey == "shared" -> CatalogAssistantFilter.Shared
                ownerKey == "unknown" -> CatalogAssistantFilter.Unknown
                ownerKey.startsWith(
                    "assistant:"
                ) -> CatalogAssistantFilter.Assistant(ownerKey.removePrefix("assistant:"))
                else -> CatalogAssistantFilter.All
            }
            filterManagedFiles(files, type, owner, query, sort)
        }
        return matching.filterNot { it.entity.relativePath in removedPaths }
    }
}

internal data class FileCatalogSelection(
    val visible: List<CatalogFile>,
    val sizeBytes: Long,
    val areaCount: Int,
    val ownerIds: List<String>,
    val incompleteOwnership: Boolean,
)

internal fun filterManagedFiles(
    files: List<CatalogFile>,
    type: ManagedFileType?,
    assistant: CatalogAssistantFilter,
    query: String,
    sort: FileManagerSort,
): List<CatalogFile> {
    val needle = query.trim()
    val matching = files.filterCatalog(type, assistant).filter {
        needle.isEmpty() || it.entity.displayName.contains(needle, ignoreCase = true) ||
            it.entity.mimeType.contains(needle, ignoreCase = true)
    }
    return matching.sortedWith(fileComparator(sort))
}

/** Single source of truth for list order; the incremental index inserts by the same comparator. */
internal fun fileComparator(sort: FileManagerSort): Comparator<CatalogFile> {
    val nameComparator = compareBy<CatalogFile, String>(String.CASE_INSENSITIVE_ORDER) { it.entity.displayName }
        .thenBy { it.entity.id }
    return when (sort) {
        FileManagerSort.NEWEST ->
            compareByDescending<CatalogFile> { it.entity.createdAt }.thenByDescending { it.entity.id }
        FileManagerSort.OLDEST -> compareBy<CatalogFile> { it.entity.createdAt }.thenBy { it.entity.id }
        FileManagerSort.LARGEST -> compareByDescending<CatalogFile> { it.entity.sizeBytes }.then(nameComparator)
        FileManagerSort.NAME -> nameComparator
    }
}

/**
 * Work only on the immutable selection shown when the cleanup sheet opened. Delegates to the single
 * planner so the preview and this list can never disagree about what counts as unreferenced.
 */
internal fun cleanupManagedFiles(
    snapshot: List<CatalogFile>,
    olderThanDays: Int?,
    nowMillis: Long,
): List<CatalogFile> = planAttachmentCleanup(
    files = snapshot,
    snapshot = AttachmentReferenceSnapshot(),
    olderThanDays = olderThanDays,
    nowMillis = nowMillis,
).candidates.map { it.file }

/** Bulk cleanup never falls back to the explicit, destructive single-file action. */
internal suspend fun cleanConfirmedAttachment(
    preview: CatalogFile,
    lookup: suspend (Long) -> ManagedFileEntity?,
    deleteIfUnused: suspend (String) -> Boolean,
): Boolean {
    if (!preview.isUnassigned || preview.entity.folder != FileFolders.UPLOAD) return false
    val current = lookup(preview.entity.id) ?: return false
    if (current != preview.entity) return false
    return deleteIfUnused(current.relativePath)
}

internal fun managedFilesSize(files: List<CatalogFile>): Long = files.fold(0L) { total, file ->
    val size = file.entity.sizeBytes.coerceAtLeast(0)
    if (Long.MAX_VALUE - total < size) Long.MAX_VALUE else total + size
}

internal fun managedExportName(name: String, id: Long): String =
    name.substringAfterLast('/').substringAfterLast('\\').filterNot { it.isISOControl() }.trim()
        .takeIf { it.isNotEmpty() && it != "." && it != ".." } ?: "file-$id"
