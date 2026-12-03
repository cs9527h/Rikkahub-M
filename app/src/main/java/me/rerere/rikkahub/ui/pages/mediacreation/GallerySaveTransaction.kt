package me.rerere.rikkahub.ui.pages.mediacreation

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.OutputStream

/** The reserved destination belongs only to this attempt; never roll back a preexisting file. */
internal suspend fun <T> saveGalleryOutput(
    source: File,
    reserve: () -> T,
    open: (T) -> OutputStream,
    publish: (T) -> Unit,
    discard: (T) -> Unit,
) {
    val coroutine = currentCoroutineContext()
    coroutine.ensureActive()
    val destination = reserve()
    try {
        open(destination).use { output ->
            source.inputStream().use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    coroutine.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                }
            }
        }
        coroutine.ensureActive()
        publish(destination)
    } catch (failure: Exception) {
        try {
            discard(destination)
        } catch (cleanup: Exception) {
            if (failure !== cleanup) failure.addSuppressed(cleanup)
        }
        throw failure
    }
}

internal fun reserveLegacyGalleryFile(directory: File, displayName: String): File {
    if (!directory.isDirectory) directory.mkdirs()
    return generateSequence(0) { it + 1 }
        .map { suffix ->
            if (suffix == 0) File(directory, displayName)
            else File(directory, "${displayName.substringBeforeLast('.')}_$suffix.${displayName.substringAfterLast('.')}")
        }
        .first { it.createNewFile() }
}
