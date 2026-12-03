package me.rerere.rikkahub.service

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

/** A provider's success status alone does not make an empty result a usable local output. */
internal suspend fun writeMediaResultFile(
    target: File,
    partial: File,
    emptyMessage: () -> String,
    saveFailedMessage: () -> String,
    write: suspend (File) -> Unit,
) {
    try {
        write(partial)
        currentCoroutineContext().ensureActive()
        check(partial.isFile && partial.length() > 0L, emptyMessage)
        check(partial.renameTo(target), saveFailedMessage)
    } finally {
        partial.delete()
    }
}
