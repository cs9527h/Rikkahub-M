package me.rerere.rikkahub.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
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

class MediaResultFileTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun emptyProviderSuccessCannotPublishAndAValidRetryCanRecover() = runBlocking {
        val directory = files.newFolder()
        val target = File(directory, "out_0.mp4")
        val partial = File(directory, "out_0.mp4.part")
        var finished = false
        val failure = runCatching {
            publish(target, partial) { it.writeBytes(byteArrayOf()) }
            finished = true
        }.exceptionOrNull()

        assertEquals("Empty media result", failure?.message)
        assertFalse(finished)
        assertFalse(target.exists())
        assertFalse(partial.exists())

        val valid = byteArrayOf(1, 2, 3)
        publish(target, partial) { it.writeBytes(valid) }
        assertArrayEquals(valid, target.readBytes())
        assertFalse(partial.exists())
    }

    @Test fun failedOrCancelledWriteDoesNotReplaceExistingTarget() = runBlocking {
        val directory = files.newFolder()
        val target = File(directory, "out_0.png").apply { writeText("existing result") }
        val partial = File(directory, "out_0.png.part")
        for (failure in listOf(IOException("interrupted result"), CancellationException("cancelled"))) {
            val result = runCatching {
                publish(target, partial) {
                    it.writeBytes(byteArrayOf(4, 5))
                    throw failure
                }
            }
            assertSame(failure, result.exceptionOrNull())
            assertEquals("existing result", target.readText())
            assertFalse(partial.exists())
        }
    }

    @Test fun emptyResultAlsoPreservesAnExistingTarget() = runBlocking {
        val directory = files.newFolder()
        val target = File(directory, "out_0.jpg").apply { writeText("existing result") }
        val partial = File(directory, "out_0.jpg.part")

        val failure = runCatching { publish(target, partial) { it.writeBytes(byteArrayOf()) } }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertEquals("Empty media result", failure?.message)
        assertEquals("existing result", target.readText())
        assertFalse(partial.exists())
    }

    private suspend fun publish(target: File, partial: File, write: suspend (File) -> Unit) =
        writeMediaResultFile(target, partial, { "Empty media result" }, { "Cannot publish result" }, write)
}
