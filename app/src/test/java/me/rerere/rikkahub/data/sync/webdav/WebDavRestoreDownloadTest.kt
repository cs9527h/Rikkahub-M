package me.rerere.rikkahub.data.sync.webdav

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.io.OutputStream

class WebDavRestoreDownloadTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun interruptedRemoteReadNeverStagesOrReplacesExistingData() = runBlocking {
        val cache = files.newFolder()
        val current = files.newFile().apply { writeText("prior live data") }
        val pending = files.newFile().apply { writeText("prior staged restore") }
        val interrupted = IOException("synthetic remote stream disconnected")
        var attempts = 0
        val result = runCatching {
            withWebDavRestoreDownload(cache, download = { temp ->
                WebDavRetry(sleeper = {}).run {
                    attempts++
                    var first = true
                    copyWebDavDownload(temp::outputStream) { buffer ->
                        if (!first) throw interrupted
                        first = false
                        buffer[0] = 1
                        1
                    }
                }
            }, stage = {
                error("An interrupted archive must not reach staging")
            }, onCleanupFailure = { error("Temporary archive could not be deleted") })
        }
        assertSame(interrupted, result.exceptionOrNull())
        assertEquals(3, attempts)
        assertEquals("prior live data", current.readText())
        assertEquals("prior staged restore", pending.readText())
        assertTrue(cache.listFiles()!!.isEmpty())
    }

    @Test fun localWriteFailureAfterPartialOutputDoesNotRetryOrStage() = runBlocking {
        val cache = files.newFolder()
        val current = files.newFile().apply { writeText("prior live data") }
        val pending = files.newFile().apply { writeText("prior staged restore") }
        val noSpace = IOException("synthetic ENOSPC")
        var attempts = 0
        val result = runCatching {
            withWebDavRestoreDownload(cache, download = { temp ->
                WebDavRetry(sleeper = {}).run {
                    attempts++
                    copyWebDavDownload(openOutput = {
                        val realOutput = temp.outputStream()
                        object : OutputStream() {
                            override fun write(value: Int) {
                                realOutput.write(value)
                                throw noSpace
                            }
                            override fun close() = realOutput.close()
                        }
                    }) { buffer ->
                        buffer[0] = 1
                        1
                    }
                }
            }, stage = {
                error("An incomplete local download must not reach staging")
            }, onCleanupFailure = { error("Temporary archive could not be deleted") })
        }

        val failure = result.exceptionOrNull() as WebDavLocalDownloadException
        assertSame(noSpace, failure.cause)
        assertTrue(failure.message.orEmpty().contains("available storage"))
        assertEquals(1, attempts)
        assertEquals("prior live data", current.readText())
        assertEquals("prior staged restore", pending.readText())
        assertTrue(cache.listFiles()!!.isEmpty())
    }

    @Test fun stagingFailurePropagatesAndRemovesDownloadedArchive() = runBlocking {
        val cache = files.newFolder()
        val failure = IOException("synthetic staging write failure")
        val result = runCatching {
            withWebDavRestoreDownload(cache, download = { it.writeText("synthetic archive") }, stage = {
                assertEquals("synthetic archive", it.readText())
                throw failure
            }, onCleanupFailure = { error("Temporary archive could not be deleted") })
        }
        assertSame(failure, result.exceptionOrNull())
        assertTrue(cache.listFiles()!!.isEmpty())
    }

    @Test fun retryStagesOnlyNewCompleteBytesAfterAnInterruptedAttempt() = runBlocking {
        val cache = files.newFolder()
        val interrupted = IOException("synthetic remote stream disconnected")
        var attempts = 0
        var staged = ""
        withWebDavRestoreDownload(cache, download = { temp ->
            WebDavRetry(sleeper = {}).run {
                attempts++
                val bytes = (if (attempts == 1) "old partial bytes" else "new").toByteArray()
                var read = false
                copyWebDavDownload(temp::outputStream) { buffer ->
                    if (!read) {
                        bytes.copyInto(buffer)
                        read = true
                        bytes.size
                    } else if (attempts == 1) {
                        throw interrupted
                    } else {
                        -1
                    }
                }
            }
        }, stage = { staged = it.readText() }, onCleanupFailure = {
            error("Temporary archive could not be deleted")
        })
        assertEquals(2, attempts)
        assertEquals("new", staged)
        assertTrue(cache.listFiles()!!.isEmpty())
    }
}
