package me.rerere.rikkahub.data.sync.webdav

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant

class WebDavCollectionTest {
    private fun item(href: String, folder: Boolean = false) = WebDavResourceInfo(
        href = href,
        displayName = href.substringAfterLast('/'),
        contentLength = 42,
        contentType = "application/zip",
        lastModified = Instant.EPOCH,
        isCollection = folder,
    )

    @Test fun retainsFirstBackupWhenCollectionIsLast() {
        val backup = item("/dav/backups/backup_20261120.zip")
        val directory = item("/dav/backups/", folder = true)
        assertEquals(
            listOf(backup),
            excludeCurrentCollection(
                listOf(backup, directory), "https://storage.example.net/dav/backups/",
            ),
        )
    }

    @Test fun keepsOtherDirectoriesButRemovesCollectionRegardlessOfResponseOrder() {
        val other = item("/dav/backups/archive/", folder = true)
        val own = item("https://storage.example.net/dav/backups/", folder = true)
        val zip = item("/dav/backups/backup_v1.zip")
        assertEquals(
            listOf(other, zip),
            excludeCurrentCollection(
                listOf(other, own, zip), "https://storage.example.net/dav/backups",
            ),
        )
    }

    @Test fun retainsRootBackupsWhenServerOmitsCollectionResponse() {
        val backup = item("/backup_1.zip")
        assertEquals(
            listOf(backup),
            excludeCurrentCollection(listOf(backup), "https://storage.example.net/"),
        )
    }

    @Test fun onlyNotFoundCreatesCollection() = runBlocking {
        var writes = 0
        val create: suspend () -> Result<Unit> = { writes++; Result.success(Unit) }
        assertTrue(ensureWebDavCollection({ Result.success(emptyList()) }, create).isSuccess)
        assertEquals(0, writes)
        val missing = WebDavException("synthetic missing collection", 404, "")
        assertTrue(ensureWebDavCollection({ Result.failure(missing) }, create).isSuccess)
        assertEquals(1, writes)
    }

    @Test fun authTimeoutOfflineAndCapacityFailuresDoNotAttemptCreation() = runBlocking {
        for (failure in listOf(
            WebDavException("synthetic authentication failure", 401, ""),
            WebDavException("synthetic forbidden", 403, ""),
            WebDavException("synthetic capacity failure", 507, ""),
            SocketTimeoutException("synthetic timeout"),
            UnknownHostException("synthetic offline"),
        )) {
            val result = ensureWebDavCollection(
                probe = { Result.failure(failure) },
                create = { error("WebDAV collection must not be written after this failure") },
            )
            assertSame(failure, result.exceptionOrNull())
        }
    }

    @Test fun cancellationPropagatesAndCreateFailureIsPreserved() = runBlocking {
        val cancelled = CancellationException("synthetic cancellation")
        val probeCancellation = runCatching {
            ensureWebDavCollection(
                probe = { Result.failure(cancelled) },
                create = { error("Cancelled probe must not create a collection") },
            )
        }
        assertSame(cancelled, probeCancellation.exceptionOrNull())

        val missing = WebDavException("synthetic missing collection", 404, "")
        val failedCreate = WebDavException("synthetic capacity failure", 507, "")
        assertSame(
            failedCreate,
            ensureWebDavCollection({ Result.failure(missing) }, { Result.failure(failedCreate) }).exceptionOrNull(),
        )
    }
}
