package me.rerere.ai.provider.providers.google

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Base64

class GoogleLocalMediaTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun recognizesAudioAndVideoHeadersWithoutTrustingFilename() {
        val fixtures = listOf(
            Triple(GoogleLocalMediaKind.AUDIO, waveHeader(), "audio/wav"),
            Triple(GoogleLocalMediaKind.AUDIO, flacHeader(), "audio/flac"),
            Triple(GoogleLocalMediaKind.VIDEO, quickTimeHeader(), "video/mov"),
        )
        for ((index, fixture) in fixtures.withIndex()) {
            val (kind, bytes, expectedMime) = fixture
            val file = folder.newFile("synthetic ${index}.unknown").apply { writeBytes(bytes) }
            val encoded = encodeGoogleLocalMedia(file.toPath().toUri().toString(), kind)
            assertEquals(expectedMime, encoded?.mimeType)
            assertEquals(Base64.getEncoder().encodeToString(bytes), encoded?.base64)
        }
    }

    @Test
    fun unknownAndMismatchedHeadersUseExistingDefaultsRegardlessOfExtension() {
        val bogusWave = folder.newFile("wrong.wav").apply { writeText("RIFFxxxxWEBP") }
        val bogusMovie = folder.newFile("wrong.mov").apply { writeBytes(quickTimeHeader().copyOf(12)) }
        assertEquals("audio/mp3", encodeGoogleLocalMedia(bogusWave.toPath().toUri().toString(), GoogleLocalMediaKind.AUDIO)?.mimeType)
        assertEquals("video/mp4", encodeGoogleLocalMedia(bogusMovie.toPath().toUri().toString(), GoogleLocalMediaKind.VIDEO)?.mimeType)
        assertEquals("audio/mp3", encodeGoogleLocalMedia(bogusMovie.toPath().toUri().toString(), GoogleLocalMediaKind.AUDIO)?.mimeType)
        assertNull(encodeGoogleLocalMedia("https://example.invalid/audio.wav", GoogleLocalMediaKind.AUDIO))
        assertNull(encodeGoogleLocalMedia("file://example.invalid/audio.wav", GoogleLocalMediaKind.AUDIO))
    }
}

internal fun waveHeader() = "RIFF".encodeToByteArray() + byteArrayOf(4, 0, 0, 0) + "WAVE".encodeToByteArray()

internal fun flacHeader() = "fLaC".encodeToByteArray() + byteArrayOf(0, 0, 0, 34) + ByteArray(34)

internal fun quickTimeHeader() =
    byteArrayOf(0, 0, 0, 16) + "ftypqt  ".encodeToByteArray() + byteArrayOf(0, 0, 0, 0)
