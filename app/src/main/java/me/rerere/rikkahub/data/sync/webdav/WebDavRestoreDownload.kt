package me.rerere.rikkahub.data.sync.webdav

import java.io.File
import java.io.IOException
import java.io.OutputStream

/** A device-side write failure is not a WebDAV network failure or a remote quota error. */
internal class WebDavLocalDownloadException(cause: IOException) : IOException(
    "Unable to save the WebDAV backup on this device. Check available storage and try again.",
    cause,
)

private inline fun <T> writeLocalDownload(action: () -> T): T = try {
    action()
} catch (failure: IOException) {
    throw WebDavLocalDownloadException(failure)
}

/** Keep network read failures outside the local-write wrapper so existing retry rules still apply. */
internal suspend fun copyWebDavDownload(
    openOutput: () -> OutputStream,
    read: suspend (ByteArray) -> Int,
) {
    val output = writeLocalDownload(openOutput)
    var pending: Throwable? = null
    try {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            if (count > 0) writeLocalDownload { output.write(buffer, 0, count) }
        }
    } catch (failure: Throwable) {
        pending = failure
        throw failure
    } finally {
        try {
            writeLocalDownload { output.close() }
        } catch (failure: WebDavLocalDownloadException) {
            if (pending == null) throw failure
            pending.addSuppressed(failure)
        }
    }
}

internal suspend fun withWebDavRestoreDownload(
    cacheDirectory: File,
    download: suspend (File) -> Unit,
    stage: suspend (File) -> Unit,
    onCleanupFailure: () -> Unit,
) {
    val temporaryArchive = writeLocalDownload { File.createTempFile("restore-", ".zip", cacheDirectory) }
    try {
        download(temporaryArchive)
        stage(temporaryArchive)
    } finally {
        if (!temporaryArchive.delete() && temporaryArchive.exists()) onCleanupFailure()
    }
}
