package me.rerere.rikkahub.data.files

import me.rerere.rikkahub.data.db.entity.ManagedFileEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * RM-050: the cleanup preview must never offer a file that is still referenced, and must retain
 * everything it cannot prove unreferenced. Every rule is asserted through the pure planner.
 */
class AttachmentCleanupTest {
    private fun file(
        id: Long,
        folder: String = FileFolders.UPLOAD,
        name: String = "$id.txt",
        bytes: Long = 10,
        created: Long = id,
        owners: Set<String> = emptySet(),
        complete: Boolean = true,
    ) = CatalogFile(
        entity = ManagedFileEntity(
            id = id,
            folder = folder,
            relativePath = "$folder/$name",
            displayName = name,
            mimeType = "text/plain",
            sizeBytes = bytes,
            createdAt = created,
            updatedAt = created,
        ),
        assistantIds = owners,
        ownershipComplete = complete,
    )

    private fun plan(
        files: List<CatalogFile>,
        snapshot: AttachmentReferenceSnapshot = AttachmentReferenceSnapshot(),
        days: Int? = null,
        now: Long = 1_000,
        lastModified: (ManagedFileEntity) -> Long? = { null },
    ) = planAttachmentCleanup(files, snapshot, days, now, lastModified)

    @Test
    fun `a file referenced by a message node is never a candidate`() {
        val referenced = file(1, owners = setOf("assistant-a"))
        val result = plan(listOf(referenced))

        assertTrue(result.candidates.isEmpty())
        assertEquals(
            AttachmentCleanupDecision.RETAIN_REFERENCED,
            result.entries.single().decision
        )
        assertEquals(1, result.referencedCount)
        assertEquals(0L, result.candidateBytes)
    }

    @Test
    fun `a file used by a user or assistant avatar is never a candidate`() {
        val avatar = file(2, folder = FileFolders.AVATARS)
        val upload = file(3)
        val result = plan(
            listOf(avatar, upload),
            snapshot = AttachmentReferenceSnapshot(avatarOwners = mapOf(upload.entity.relativePath to setOf("user")))
        )

        assertEquals(listOf(2L, 3L), result.entries.map { it.entity.id })
        assertTrue(result.candidates.isEmpty())
        assertEquals(1, result.referencedCount)
        assertEquals(1, result.entries.first { it.entity.id == 3L }.evidence.avatarOwners)
    }

    @Test
    fun `a running backup or restore retains every file`() {
        val result = plan(
            listOf(file(1), file(2)),
            snapshot = AttachmentReferenceSnapshot(backupActive = true)
        )

        assertTrue(result.backupActive)
        assertTrue(result.candidates.isEmpty())
        assertEquals(
            listOf(AttachmentCleanupDecision.RETAIN_BACKUP_ACTIVE, AttachmentCleanupDecision.RETAIN_BACKUP_ACTIVE),
            result.entries.map { it.decision }
        )
        assertEquals(2, result.retainCount(AttachmentCleanupDecision.RETAIN_BACKUP_ACTIVE))
    }

    @Test
    fun `only a file with no reference at all becomes a candidate`() {
        val result = plan(listOf(file(7, bytes = 2048)))

        val entry = result.entries.single()
        assertEquals(AttachmentCleanupDecision.CANDIDATE, entry.decision)
        assertTrue(entry.isCandidate)
        assertEquals(2048L, entry.sizeBytes)
        assertEquals(2048L, result.candidateBytes)
        assertEquals(AttachmentCleanupEvidence(true, 0, 0, false), entry.evidence)
    }

    @Test
    fun `an incomplete reference scan retains the file instead of guessing`() {
        val result = plan(listOf(file(4, complete = false)))

        assertEquals(
            AttachmentCleanupDecision.RETAIN_OWNERSHIP_UNKNOWN,
            result.entries.single().decision
        )
        assertTrue(result.candidates.isEmpty())
        assertEquals(1, result.unknownCount)
        assertFalse(result.entries.single().evidence.referenceScanComplete)
    }

    @Test
    fun `unsupported folders and files inside the age window are retained with their own reason`() {
        val now = TimeUnit.DAYS.toMillis(100)
        val cutoff = now - TimeUnit.DAYS.toMillis(7)
        val result = plan(
            files = listOf(
                file(1, folder = FileFolders.AVATARS),
                file(2, created = cutoff),
                file(3, created = cutoff - 1)
            ),
            days = 7,
            now = now
        )

        assertEquals(
            AttachmentCleanupDecision.RETAIN_UNSUPPORTED_FOLDER,
            result.entries.first { it.entity.id == 1L }.decision
        )
        assertEquals(
            AttachmentCleanupDecision.RETAIN_TOO_RECENT,
            result.entries.first { it.entity.id == 2L }.decision
        )
        assertEquals(listOf(3L), result.candidates.map { it.entity.id })
        assertEquals(cutoff, result.ageCutoffMillis)
    }

    @Test
    fun `an empty library produces an empty plan and an empty first page`() {
        val result = plan(emptyList())

        assertTrue(result.entries.isEmpty())
        assertTrue(result.candidates.isEmpty())
        assertTrue(result.retained.isEmpty())
        assertEquals(0L, result.candidateBytes)
        assertNull(result.ageCutoffMillis)

        val page = pageAttachmentCleanup(result.candidates, pageIndex = 0)
        assertTrue(page.isEmpty)
        assertEquals(0, page.pageCount)
        assertEquals(0, page.totalCount)
        assertFalse(page.hasPrevious)
        assertFalse(page.hasNext)
    }

    @Test
    fun `preview paging is bounded, clamped and covers every candidate exactly once`() {
        val entries = (1L..45L).map { id -> file(id) }
        val candidates = plan(entries).candidates
        assertEquals(45, candidates.size)

        val seen = mutableListOf<Long>()
        var index = 0
        while (true) {
            val page = pageAttachmentCleanup(candidates, index, pageSize = 20)
            assertEquals(3, page.pageCount)
            assertEquals(45, page.totalCount)
            assertEquals(index, page.pageIndex)
            seen += page.items.map { it.entity.id }
            if (!page.hasNext) break
            index++
        }
        assertEquals((1L..45L).toList(), seen)
        assertEquals(3, index + 1)

        val tooFar = pageAttachmentCleanup(candidates, 99, pageSize = 20)
        assertEquals(2, tooFar.pageIndex)
        assertEquals(listOf(41L, 42L, 43L, 44L, 45L), tooFar.items.map { it.entity.id })
        assertFalse(tooFar.hasNext)

        val negative = pageAttachmentCleanup(candidates, -3, pageSize = 20)
        assertEquals(0, negative.pageIndex)
        assertFalse(negative.hasPrevious)
    }

    @Test
    fun `preview shows the disk modification time and falls back to the indexed one`() {
        val onDisk = plan(
            listOf(file(1, created = 100)),
            lastModified = { 777L }
        )
        assertEquals(777L, onDisk.entries.single().lastModifiedMillis)

        val missing = plan(
            listOf(file(2, created = 100)),
            lastModified = { null }
        )
        assertEquals(100L, missing.entries.single().lastModifiedMillis)

        val zero = plan(
            listOf(file(3, created = 100)),
            lastModified = { 0L }
        )
        assertEquals(100L, zero.entries.single().lastModifiedMillis)
    }

    @Test
    fun `candidate sizes saturate instead of overflowing`() {
        val result = plan(listOf(file(1, bytes = Long.MAX_VALUE), file(2, bytes = 10)))
        assertEquals(Long.MAX_VALUE, result.candidateBytes)
    }

    @Test
    fun `cleanup decisions are derived from the shared snapshot without mutating it`() {
        val upload = file(1)
        val owners = mapOf(upload.entity.relativePath to setOf("user"))
        val snapshot = AttachmentReferenceSnapshot(backupActive = false, avatarOwners = owners)

        assertEquals(
            AttachmentCleanupDecision.RETAIN_REFERENCED,
            classifyAttachmentCleanup(upload, snapshot)
        )
        assertEquals(owners, snapshot.avatarOwners)
        assertTrue(upload.isUnassigned)
    }

    @Test
    fun `backup lease stays active until every holder releases it`() {
        val first = BackupFileLease.acquire()
        val second = BackupFileLease.acquire()
        try {
            assertTrue(BackupFileLease.isActive)
            first.close()
            assertTrue(BackupFileLease.isActive)
            first.close() // Double close must not hide the remaining holder.
            assertTrue(BackupFileLease.isActive)
        } finally {
            second.close()
        }
        assertFalse(BackupFileLease.isActive)
        assertEquals(0, BackupFileLease.activeLeasesForTest())
    }
}
