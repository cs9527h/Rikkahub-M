package me.rerere.rikkahub.ui.pages.setting

import me.rerere.rikkahub.data.files.CatalogFile
import me.rerere.rikkahub.data.files.FileFolders

/**
 * Incremental view index over the managed-file catalog.
 *
 * Every catalog emission used to be re-filtered and re-sorted from scratch, so uploading one
 * file re-ordered the whole library on the background dispatcher before the list could update.
 * This index keeps one sorted copy per storage area and sort order and patches it with the
 * difference between emissions: entries that did not change keep their position, additions are
 * inserted at their sorted slot, removals are dropped. A query, type or owner edit then only
 * scans the cached order instead of sorting the filtered result again.
 *
 * The class is intentionally not thread safe; call [select] from a single owner (the file page
 * confines it to one coroutine inside `produceState`) on a background dispatcher. Files, avatar
 * ownership and the filters are immutable snapshots, so a stale computation can be discarded by
 * the caller without touching this state.
 */
internal class FileCatalogIndex {
    private val sorted = HashMap<Pair<String, FileManagerSort>, MutableList<CatalogFile>>()
    private var files: List<CatalogFile> = emptyList()
    private var avatarOwners: Map<String, Set<String>> = emptyMap()

    /** Number of full area sorts; incremented only when a cached order has to be built anew. */
    var sortBuilds: Int = 0
        private set

    /** Number of emissions applied as a patch to the cached order instead of a rebuild. */
    var incrementalPasses: Int = 0
        private set

    @Synchronized
    fun select(
        files: List<CatalogFile>,
        avatarOwners: Map<String, Set<String>>,
        assistantNames: Map<String, String>,
        filters: FileCatalogFilters,
    ): FileCatalogSelection {
        update(files, avatarOwners)
        val areaFiles = sortedArea(filters.storageArea, filters.sort)
        val visible = visibleIn(areaFiles, filters)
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

    private fun update(next: List<CatalogFile>, nextAvatarOwners: Map<String, Set<String>>) {
        if (next === files && nextAvatarOwners == avatarOwners) return
        // Avatar ownership decides which area a path belongs to, so a change invalidates areas.
        if (nextAvatarOwners != avatarOwners || sorted.isEmpty()) {
            sorted.clear()
            files = next
            avatarOwners = nextAvatarOwners
            return
        }
        val previous = files.associateBy { it.entity.relativePath }
        val current = next.associateBy { it.entity.relativePath }
        var patched = false
        for ((key, list) in sorted) {
            val area = key.first
            val sort = key.second
            var touched = false
            if (list.any { it.entity.relativePath !in current }) {
                list.removeAll { it.entity.relativePath !in current }
                touched = true
            }
            // A changed entity can move under the current comparator; drop it and reinsert.
            for (index in list.indices.reversed()) {
                val entry = list[index]
                val before = previous[entry.entity.relativePath]
                if (before == null || before != entry) {
                    list.removeAt(index)
                    touched = true
                }
            }
            for (entry in next) {
                val before = previous[entry.entity.relativePath]
                if (before === entry || before == entry) continue
                if (!belongsTo(entry, area)) continue
                insert(list, entry, sort)
                touched = true
            }
            if (touched) patched = true
        }
        files = next
        avatarOwners = nextAvatarOwners
        if (patched) incrementalPasses++
    }

    private fun sortedArea(area: String, sort: FileManagerSort): List<CatalogFile> {
        sorted[area to sort]?.let { return it }
        val built = files.filter { belongsTo(it, area) }
            .sortedWith(fileComparator(sort))
            .toMutableList()
        sortBuilds++
        sorted[area to sort] = built
        return built
    }

    private fun belongsTo(file: CatalogFile, area: String): Boolean {
        val avatar = file.entity.folder == FileFolders.AVATARS || file.entity.relativePath in avatarOwners
        return avatar == (area == STORAGE_AREA_AVATARS)
    }

    private fun insert(list: MutableList<CatalogFile>, file: CatalogFile, sort: FileManagerSort) {
        val comparator = fileComparator(sort)
        var low = 0
        var high = list.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (comparator.compare(list[mid], file) <= 0) low = mid + 1 else high = mid
        }
        list.add(low, file)
    }

    /** Order-preserving scan of the cached area order; identical to filtering then sorting. */
    private fun visibleIn(areaFiles: List<CatalogFile>, filters: FileCatalogFilters): List<CatalogFile> {
        val needle = filters.query.trim()
        val avatarArea = filters.storageArea == STORAGE_AREA_AVATARS
        return areaFiles.filter { file ->
            val entity = file.entity
            if (filters.type != null && file.type != filters.type) return@filter false
            if (needle.isNotEmpty() &&
                !entity.displayName.contains(needle, ignoreCase = true) &&
                !entity.mimeType.contains(needle, ignoreCase = true)
            ) {
                return@filter false
            }
            if (entity.relativePath in filters.removedPaths) return@filter false
            if (avatarArea) {
                val owners = avatarOwners[entity.relativePath].orEmpty()
                when (filters.ownerKey) {
                    "all" -> true
                    "user" -> "user" in owners
                    "shared" -> owners.size > 1
                    "unassigned" -> owners.isEmpty()
                    else -> filters.ownerKey in owners
                }
            } else {
                when (filters.ownerKey) {
                    "unassigned" -> file.isUnassigned
                    "shared" -> file.isShared
                    "unknown" -> !file.ownershipComplete
                    else -> if (filters.ownerKey.startsWith(ASSISTANT_OWNER_PREFIX)) {
                        filters.ownerKey.removePrefix(ASSISTANT_OWNER_PREFIX) in file.assistantIds
                    } else {
                        true
                    }
                }
            }
        }
    }

    private companion object {
        const val ASSISTANT_OWNER_PREFIX = "assistant:"
    }
}
