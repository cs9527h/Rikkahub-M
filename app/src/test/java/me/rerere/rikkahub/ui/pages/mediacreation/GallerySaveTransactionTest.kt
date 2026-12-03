package me.rerere.rikkahub.ui.pages.mediacreation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.OutputStream

class GallerySaveTransactionTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun writeFailureDoesNotPublishOrReplaceExistingDestination() = runBlocking {
        val directory = files.newFolder()
        val original = File(directory, "same.jpg").apply { writeText("previous picture") }
        val source = files.newFile().apply { writeText("synthetic image bytes") }
        val failure = IOException("synthetic write failure")
        var published = false
        val result = runCatching {
            saveGalleryOutput(source,
                reserve = { reserveLegacyGalleryFile(directory, original.name) },
                open = {
                    val target = it.outputStream()
                    object : OutputStream() {
                        override fun write(value: Int) {
                            target.write(value)
                            throw failure
                        }
                        override fun close() = target.close()
                    }
                },
                publish = { published = true },
                discard = { assertTrue(it.delete()) },
            )
        }
        assertSame(failure, result.exceptionOrNull())
        assertFalse(published)
        assertEquals("previous picture", original.readText())
        assertEquals(listOf(original.name), directory.list()!!.toList())
    }

    @Test fun failedPublicationDoesNotReturnSuccessAndDiscardsItsOutput() = runBlocking {
        val directory = files.newFolder()
        val source = files.newFile().apply { writeText("synthetic video bytes") }
        val failure = IOException("synthetic publication rejected")
        val result = runCatching {
            saveGalleryOutput(source,
                reserve = { reserveLegacyGalleryFile(directory, "test.mp4") },
                open = { it.outputStream() },
                publish = {
                    assertArrayEquals(source.readBytes(), it.readBytes())
                    throw failure
                },
                discard = { assertTrue(it.delete()) },
            )
        }
        assertSame(failure, result.exceptionOrNull())
        assertTrue(directory.list()!!.isEmpty())
    }

    @Test fun cancellingDuringOutputDiscardsPartialFileAndPreservesCancellation() = runBlocking {
        val directory = files.newFolder()
        val source = files.newFile().apply { writeBytes(ByteArray(32_000)) }
        val job = Job()
        val cancellation = CancellationException("cancelled during write")
        var published = false
        var discarded = false
        val result = runCatching {
            withContext(job) {
                saveGalleryOutput(source,
                    reserve = { reserveLegacyGalleryFile(directory, "test.mp4") },
                    open = {
                        val target = it.outputStream()
                        object : OutputStream() {
                            override fun write(value: Int) {
                                target.write(value)
                                job.cancel(cancellation)
                            }
                            override fun close() = target.close()
                        }
                    },
                    publish = { published = true },
                    discard = {
                        assertTrue(it.delete())
                        discarded = true
                    },
                )
            }
        }
        assertEquals(cancellation.message, result.exceptionOrNull()?.message)
        assertTrue(result.exceptionOrNull() is CancellationException)
        assertTrue(discarded)
        assertFalse(published)
        assertTrue(directory.list()!!.isEmpty())
    }

    @Test fun successfulSavePublishesCompleteBytesAndReturnsWithoutDiscarding() = runBlocking {
        val directory = files.newFolder()
        val original = File(directory, "same.jpg").apply { writeText("previous picture") }
        val source = files.newFile().apply { writeBytes(ByteArray(32_000) { it.toByte() }) }
        var published: File? = null
        saveGalleryOutput(source,
            reserve = { reserveLegacyGalleryFile(directory, original.name) },
            open = { it.outputStream() },
            publish = {
                assertArrayEquals(source.readBytes(), it.readBytes())
                published = it
            },
            discard = { error("must not discard a successful save") },
        )
        assertEquals("same_1.jpg", published?.name)
        assertEquals("previous picture", original.readText())
    }
}
