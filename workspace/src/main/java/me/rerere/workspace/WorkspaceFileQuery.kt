package me.rerere.workspace

/** 当前目录内的纯客户端过滤与容量汇总，便于单测，不依赖 Compose。 */
object WorkspaceFileQuery {
    fun filter(entries: List<WorkspaceFileEntry>, query: String): List<WorkspaceFileEntry> {
        val clean = query.trim()
        if (clean.isEmpty()) return entries
        return entries.filter { entry ->
            entry.name.contains(clean, ignoreCase = true) || entry.path.contains(clean, ignoreCase = true)
        }
    }

    fun totalSizeBytes(entries: List<WorkspaceFileEntry>): Long =
        entries.sumOf { it.sizeBytes }
}
