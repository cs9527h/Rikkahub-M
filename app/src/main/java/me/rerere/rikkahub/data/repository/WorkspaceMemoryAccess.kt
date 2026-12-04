package me.rerere.rikkahub.data.repository

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.rerere.rikkahub.data.db.dao.WorkspaceDAO
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity

/**
 * Orders the local workspace deletion with bounded chat-memory tool execution. No DB
 * transaction is held while acquiring the separate memory repository's write lock.
 */
internal class WorkspaceMemoryAccess(private val dao: WorkspaceDAO) {
    private val gate = Mutex()

    suspend fun isLive(id: String): Boolean = dao.getById(id) != null

    suspend fun <T : Any> whileLive(id: String, block: suspend () -> T): T? = gate.withLock {
        if (!isLive(id)) null else block()
    }

    suspend fun removeWorkspace(id: String): WorkspaceEntity? = gate.withLock {
        val workspace = dao.getById(id) ?: return@withLock null
        dao.deleteById(id)
        workspace
    }
}
