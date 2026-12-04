package me.rerere.rikkahub.service

import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.uuid.Uuid

/** Serializes local lifecycle transitions for one record, without locking generation across records. */
internal class MediaCreationTransitions {
    private class Entry {
        val mutex = Mutex()
        var users = 0
    }

    private val entries = mutableMapOf<Uuid, Entry>()

    suspend fun <T> serialize(id: Uuid, transition: suspend () -> T): T {
        val entry = synchronized(entries) { entries.getOrPut(id, ::Entry).also { it.users++ } }
        try {
            return entry.mutex.withLock { transition() }
        } finally {
            synchronized(entries) {
                entry.users--
                if (entry.users == 0) entries.remove(id)
            }
        }
    }

    /** Keep retry/recovery out until both the current runner and its record are gone. */
    suspend fun <T> deleteAfterStopping(
        id: Uuid,
        takeRunner: () -> Job?,
        deleteRecord: suspend () -> T,
    ): T = serialize(id) {
        takeRunner()?.cancelAndJoin()
        deleteRecord()
    }

    /** The enumeration was a snapshot; read the current active record inside the same gate as stop. */
    suspend fun <T : Any> resumeActive(
        id: Uuid,
        readActive: suspend () -> T?,
        resume: suspend (T) -> Unit,
    ) = serialize(id) {
        readActive()?.let { resume(it) }
        Unit
    }
}
