package me.rerere.rikkahub.data.files

import me.rerere.rikkahub.data.db.entity.ManagedFileEntity
import java.util.concurrent.TimeUnit

/**
 * Why a managed file is or is not offered for cleanup. Every non-candidate value is a *retain*: the
 * preview may only show a file when the scan proved nobody references it.
 */
enum class AttachmentCleanupDecision {
    /** Message/avatar/backup scans all ran to completion and found no reference. */
    CANDIDATE,

    /** A message node, favorite, avatar or settings value still references the file. */
    RETAIN_REFERENCED,

    /** The ownership scan was truncated or overtaken by a write, so absence is not proven. */
    RETAIN_OWNERSHIP_UNKNOWN,

    /** A backup is archiving files, or a restore is installing them. */
    RETAIN_BACKUP_ACTIVE,

    /** Only chat uploads are cleaned here; avatars have their own quarantine path. */
    RETAIN_UNSUPPORTED_FOLDER,

    /** Inside the requested age window. */
    RETAIN_TOO_RECENT,
}

/** What the preview shows as the evidence for a decision. All counts are of references found. */
data class AttachmentCleanupEvidence(
    val referenceScanComplete: Boolean,
    val owningAssistants: Int,
    val avatarOwners: Int,
    val backupActive: Boolean,
)

data class AttachmentCleanupEntry(
    val file: CatalogFile,
    val decision: AttachmentCleanupDecision,
    val sizeBytes: Long,
    /** Disk modification time when it could be read, otherwise the indexed update time. */
    val lastModifiedMillis: Long,
    val evidence: AttachmentCleanupEvidence,
) {
    val entity: ManagedFileEntity get() = file.entity
    val relativePath: String get() = file.entity.relativePath
    val isCandidate: Boolean get() = decision == AttachmentCleanupDecision.CANDIDATE
}

/** External state that is not part of the managed-file row but can protect files during a sweep. */
data class AttachmentReferenceSnapshot(
    /** true while a backup/restore leases the managed folders; unknown states must arrive as true. */
    val backupActive: Boolean = false,
    /** relativePath -> owners ("user"/"assistant:<id>") from the current settings. */
    val avatarOwners: Map<String, Set<String>> = emptyMap(),
)

data class AttachmentCleanupPlan(
    val entries: List<AttachmentCleanupEntry>,
    val ageCutoffMillis: Long?,
    val backupActive: Boolean,
) {
    val candidates: List<AttachmentCleanupEntry> = entries.filter { it.isCandidate }
    val retained: List<AttachmentCleanupEntry> = entries.filterNot { it.isCandidate }
    val candidateBytes: Long = candidates.fold(0L) { total, entry -> saturatedAdd(total, entry.sizeBytes) }

    val referencedCount: Int
        get() = retained.count { it.decision == AttachmentCleanupDecision.RETAIN_REFERENCED }
    val unknownCount: Int
        get() = retained.count { it.decision == AttachmentCleanupDecision.RETAIN_OWNERSHIP_UNKNOWN }

    fun retainCount(decision: AttachmentCleanupDecision): Int = retained.count { it.decision == decision }

    companion object {
        val EMPTY = AttachmentCleanupPlan(emptyList(), null, backupActive = false)
    }
}

/**
 * Builds the cleanup preview: one entry per indexed file, sorted by the input order, never deleting or
 * filtering silently. The scan is pure so the fail-safe rules stay testable without Android or Room.
 *
 * [olderThanDays] == null means no age limit. [lastModifiedMillis] reads the file on disk; a missing,
 * unreadable or non-positive value falls back to the indexed update time so the preview still shows one.
 */
fun planAttachmentCleanup(
    files: List<CatalogFile>,
    snapshot: AttachmentReferenceSnapshot = AttachmentReferenceSnapshot(),
    olderThanDays: Int?,
    nowMillis: Long,
    lastModifiedMillis: (ManagedFileEntity) -> Long? = { null },
): AttachmentCleanupPlan {
    require(olderThanDays == null || olderThanDays > 0) { "Age limit must be positive" }
    val cutoff = olderThanDays?.let { nowMillis - TimeUnit.DAYS.toMillis(it.toLong()) }
    val entries = files.map { file ->
        val entity = file.entity
        val avatarOwners = snapshot.avatarOwners[entity.relativePath]?.size ?: 0
        val evidence = AttachmentCleanupEvidence(
            referenceScanComplete = file.ownershipComplete,
            owningAssistants = file.assistantIds.size,
            avatarOwners = avatarOwners,
            backupActive = snapshot.backupActive,
        )
        AttachmentCleanupEntry(
            file = file,
            decision = classifyAttachmentCleanup(file, snapshot, avatarOwners, cutoff),
            sizeBytes = entity.sizeBytes.coerceAtLeast(0),
            lastModifiedMillis = lastModifiedMillis(entity)?.takeIf { it > 0 } ?: entity.updatedAt,
            evidence = evidence,
        )
    }
    return AttachmentCleanupPlan(entries = entries, ageCutoffMillis = cutoff, backupActive = snapshot.backupActive)
}

/** Single-file classification, shared by the preview and by callers that re-check one file. */
fun classifyAttachmentCleanup(
    file: CatalogFile,
    snapshot: AttachmentReferenceSnapshot,
    avatarOwners: Int = snapshot.avatarOwners[file.entity.relativePath]?.size ?: 0,
    ageCutoffMillis: Long? = null,
): AttachmentCleanupDecision = when {
    file.entity.folder != FileFolders.UPLOAD -> AttachmentCleanupDecision.RETAIN_UNSUPPORTED_FOLDER
    snapshot.backupActive -> AttachmentCleanupDecision.RETAIN_BACKUP_ACTIVE
    !file.ownershipComplete -> AttachmentCleanupDecision.RETAIN_OWNERSHIP_UNKNOWN
    file.assistantIds.isNotEmpty() -> AttachmentCleanupDecision.RETAIN_REFERENCED
    avatarOwners > 0 -> AttachmentCleanupDecision.RETAIN_REFERENCED
    ageCutoffMillis != null && file.entity.createdAt >= ageCutoffMillis -> AttachmentCleanupDecision.RETAIN_TOO_RECENT
    else -> AttachmentCleanupDecision.CANDIDATE
}

data class AttachmentCleanupPage(
    val items: List<AttachmentCleanupEntry>,
    val pageIndex: Int,
    val pageCount: Int,
    val totalCount: Int,
) {
    val hasPrevious: Boolean get() = pageIndex > 0
    val hasNext: Boolean get() = pageIndex + 1 < pageCount
    val isEmpty: Boolean get() = items.isEmpty()
}

/** Bounded preview paging; an out-of-range index clamps instead of throwing at the UI. */
fun pageAttachmentCleanup(
    entries: List<AttachmentCleanupEntry>,
    pageIndex: Int,
    pageSize: Int = CLEANUP_PREVIEW_PAGE_SIZE,
): AttachmentCleanupPage {
    require(pageSize > 0) { "Page size must be positive" }
    val pageCount = if (entries.isEmpty()) 0 else (entries.size + pageSize - 1) / pageSize
    val clamped = pageIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
    val start = clamped * pageSize
    if (pageCount == 0 || start >= entries.size) {
        return AttachmentCleanupPage(emptyList(), 0, pageCount, entries.size)
    }
    val end = minOf(start + pageSize, entries.size)
    return AttachmentCleanupPage(entries.subList(start, end), clamped, pageCount, entries.size)
}

/** Saturation keeps the sum printable when metadata is corrupt. */
fun saturatedAdd(left: Long, right: Long): Long =
    if (Long.MAX_VALUE - left < right) Long.MAX_VALUE else left + right

const val CLEANUP_PREVIEW_PAGE_SIZE = 20
