package me.rerere.rikkahub.ui.pages.setting

import me.rerere.rikkahub.data.db.entity.ManagedFileEntity
import me.rerere.rikkahub.data.files.CatalogFile
import me.rerere.rikkahub.data.files.ManagedFileType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileCatalogIndexTest {
    private fun file(
        id: Long,
        folder: String = "upload",
        name: String = "file-$id.bin",
        mime: String = "application/octet-stream",
        size: Long = id * 10,
        owners: Set<String> = emptySet(),
        complete: Boolean = true,
    ) = CatalogFile(
        ManagedFileEntity(id, folder, "$folder/$id", name, mime, size, id, id),
        owners,
        ownershipComplete = complete,
    )

    private fun filters(
        area: String = STORAGE_AREA_CHAT,
        type: ManagedFileType? = null,
        ownerKey: String = "all",
        query: String = "",
        sort: FileManagerSort = FileManagerSort.NEWEST,
        removedPaths: Set<String> = emptySet(),
    ) = FileCatalogFilters(area, type, ownerKey, query, sort, removedPaths)

    private val assistantNames = mapOf("a" to "Alpha", "b" to "Beta", "user" to "Me")
    private val avatarOwners = mapOf<String, Set<String>>()

    @Test fun `cached orders match a fresh selection for every sort and filter`() {
        val files = (1L..120L).map { id ->
            file(
                id,
                folder = if (id % 7 == 0L) "avatars" else "upload",
                name = if (id % 3 == 0L) "Report-$id.PDF" else "clip-$id.mp4",
                mime = when {
                    id % 3 == 0L -> "application/pdf"
                    id % 5 == 0L -> "video/mp4"
                    else -> "application/octet-stream"
                },
                owners = when {
                    id % 4 == 0L -> setOf("a")
                    id % 4 == 1L -> setOf("a", "b")
                    else -> emptySet()
                },
            )
        }
        val index = FileCatalogIndex()
        for (sort in FileManagerSort.entries) {
            for (type in listOf(null, ManagedFileType.DOCUMENT, ManagedFileType.VIDEO)) {
                for (owner in listOf("all", "unassigned", "shared", "unknown", "assistant:a")) {
                    for (query in listOf("", "report", "mp4")) {
                        val expected = filters(type = type, ownerKey = owner, query = query, sort = sort)
                            .select(files, avatarOwners, assistantNames)
                        val actual = index.select(
                            files,
                            avatarOwners,
                            assistantNames,
                            filters(type = type, ownerKey = owner, query = query, sort = sort),
                        )
                        assertEquals(
                            "sort=$sort type=$type owner=$owner query=$query",
                            expected.visible.map { it.entity.relativePath },
                            actual.visible.map { it.entity.relativePath },
                        )
                        assertEquals(expected.areaCount, actual.areaCount)
                        assertEquals(expected.sizeBytes, actual.sizeBytes)
                        assertEquals(expected.ownerIds, actual.ownerIds)
                        assertEquals(expected.incompleteOwnership, actual.incompleteOwnership)
                    }
                }
            }
        }
    }

    @Test fun `new upload patches the cached order without sorting again`() {
        val files = (1L..50L).map { file(it, size = it) }
        val index = FileCatalogIndex()
        index.select(files, avatarOwners, assistantNames, filters())
        assertEquals(1, index.sortBuilds)

        val added = files + file(999, name = "new.bin", size = 250)
        val actual = index.select(added, avatarOwners, assistantNames, filters())
        assertEquals("an insertion must not re-sort the area", 1, index.sortBuilds)
        assertEquals(1, index.incrementalPasses)
        assertEquals(
            filters().select(added, avatarOwners, assistantNames).visible.map { it.entity.relativePath },
            actual.visible.map { it.entity.relativePath },
        )
        assertEquals(51, actual.areaCount)
    }

    @Test fun `removed and resized files keep the remaining order`() {
        val files = (1L..40L).map { file(it, size = it) }
        val index = FileCatalogIndex()
        index.select(files, avatarOwners, assistantNames, filters())
        val changed = files.filterNot { it.entity.id == 3L }.map {
            if (it.entity.id == 20L) file(20, size = 9999) else it
        }
        val actual = index.select(changed, avatarOwners, assistantNames, filters(sort = FileManagerSort.LARGEST))
        assertEquals(
            filters(sort = FileManagerSort.LARGEST).select(changed, avatarOwners, assistantNames)
                .visible.map { it.entity.relativePath },
            actual.visible.map { it.entity.relativePath },
        )
        assertEquals(39, actual.areaCount)
    }

    @Test fun `filter edits reuse the sorted area`() {
        val files = (1L..30L).map { file(it, name = "n-$it.bin") }
        val index = FileCatalogIndex()
        index.select(files, avatarOwners, assistantNames, filters())
        val builds = index.sortBuilds
        index.select(files, avatarOwners, assistantNames, filters(query = "n-1", type = ManagedFileType.OTHER))
        index.select(files, avatarOwners, assistantNames, filters(ownerKey = "unassigned"))
        assertEquals(builds, index.sortBuilds)
    }

    @Test fun `avatar ownership change rebuilds areas and keeps legacy paths out of chat`() {
        val files = listOf(
            file(1, name = "legacy.png", mime = "image/png"),
            file(2, folder = "avatars", name = "avatar.png", mime = "image/png"),
        )
        val index = FileCatalogIndex()
        val before = index.select(files, emptyMap(), assistantNames, filters())
        assertEquals(listOf("upload/1"), before.visible.map { it.entity.relativePath })

        val owners = mapOf("upload/1" to setOf("assistant:a"))
        for (filter in listOf(
            filters(),
            filters(area = STORAGE_AREA_AVATARS),
            filters(area = STORAGE_AREA_AVATARS, ownerKey = "assistant:a"),
        )) {
            assertEquals(
                filter.select(files, owners, assistantNames).visible.map { it.entity.relativePath },
                index.select(files, owners, assistantNames, filter).visible.map { it.entity.relativePath },
            )
        }
        // A legacy upload path claimed by an avatar owner leaves the chat area immediately.
        assertTrue(index.select(files, owners, assistantNames, filters()).visible.isEmpty())
        assertEquals(
            listOf("avatars/2", "upload/1"),
            index.select(files, owners, assistantNames, filters(area = STORAGE_AREA_AVATARS)).visible.map { it.entity.relativePath },
        )
        assertEquals(
            listOf("upload/1"),
            index.select(files, owners, assistantNames, filters(area = STORAGE_AREA_AVATARS, ownerKey = "assistant:a"))
                .visible.map { it.entity.relativePath },
        )
    }

    @Test fun `removed paths stay hidden without touching the cached order`() {
        val files = (1L..10L).map { file(it) }
        val index = FileCatalogIndex()
        index.select(files, avatarOwners, assistantNames, filters())
        val hidden = filters(removedPaths = setOf("upload/4", "upload/5"))
        val actual = index.select(files, avatarOwners, assistantNames, hidden)
        assertTrue(actual.visible.none { it.entity.relativePath in hidden.removedPaths })
        assertEquals(10, actual.areaCount)
    }

    @Test fun `ten thousand files stay consistent after an incremental insert`() {
        val files = (1L..10_000L).map { file(it, name = "f-$it.txt", mime = "text/plain", size = it) }
        val index = FileCatalogIndex()
        val first = index.select(files, avatarOwners, assistantNames, filters(sort = FileManagerSort.NAME))
        assertEquals(10_000, first.areaCount)

        val added = files + file(10_001, name = "f-5000a.txt", mime = "text/plain", size = 1)
        val actual = index.select(added, avatarOwners, assistantNames, filters(sort = FileManagerSort.NAME))
        assertEquals(10_001, actual.areaCount)
        assertEquals(
            filters(sort = FileManagerSort.NAME).select(added, avatarOwners, assistantNames).visible.map { it.entity.relativePath },
            actual.visible.map { it.entity.relativePath },
        )
        assertEquals(1, index.sortBuilds)
    }
}
