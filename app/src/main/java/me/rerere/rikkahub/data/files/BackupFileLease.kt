package me.rerere.rikkahub.data.files

import java.util.concurrent.atomic.AtomicInteger

/**
 * Process-wide lease taken while a backup archives managed files or a restore installs them.
 *
 * Both directions reference the same files the cleanup preview inspects:
 * - a backup that loses a file to cleanup silently produces an incomplete archive;
 * - a restore is writing files that no database row references yet.
 *
 * So every candidate counts as referenced while a lease is held, and a lease that cannot be read is
 * treated as active. This is advisory only: it never replaces the per-path reference fence that runs
 * at deletion time.
 */
object BackupFileLease {
    private val active = AtomicInteger()

    val isActive: Boolean get() = active.get() > 0

    fun acquire(): Lease = Lease()

    /** Only for tests; production code always closes a [Lease]. */
    internal fun activeLeasesForTest(): Int = active.get()

    class Lease internal constructor() : AutoCloseable {
        private var released = false

        init {
            active.incrementAndGet()
        }

        override fun close() {
            if (released) return
            released = true
            // Never let a double release make the counter negative, which would hide an active lease.
            active.updateAndGet { current -> if (current > 0) current - 1 else 0 }
        }
    }
}
