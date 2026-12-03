package me.rerere.rikkahub.data.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedChatAttachmentsTest {
    private data class Fixture(val name: String, val mime: String?, val copySucceeds: Boolean = true)

    @Test
    fun `unknown type and failed copy cannot shift the next attachment's identity or type`() {
        val fixtures = listOf(
            Fixture("unknown.bin", null),
            Fixture("landscape.jpg", " IMAGE/JPEG "),
            Fixture("unreadable.mp4", "video/mp4", copySucceeds = false),
            Fixture("voice.m4a", "audio/mp4"),
            Fixture("clip.mp4", "video/mp4"),
            Fixture("guide.pdf", "application/pdf"),
        )
        val copied = mutableListOf<String>()
        val result = prepareSharedChatAttachments(
            fixtures,
            metadata = { SharedChatAttachmentMetadata(it.name, it.mime) },
            copy = {
                copied.add(it.name)
                "file:///managed/${it.name}".takeIf { _ -> it.copySucceeds }
            },
        )

        assertEquals(
            listOf("landscape.jpg", "unreadable.mp4", "voice.m4a", "clip.mp4", "guide.pdf"),
            copied,
        )
        assertEquals(
            listOf(
                SharedChatAttachment("file:///managed/landscape.jpg", "landscape.jpg", "image/jpeg", SharedChatAttachmentKind.Image),
                SharedChatAttachment("file:///managed/voice.m4a", "voice.m4a", "audio/mp4", SharedChatAttachmentKind.Audio),
                SharedChatAttachment("file:///managed/clip.mp4", "clip.mp4", "video/mp4", SharedChatAttachmentKind.Video),
                SharedChatAttachment("file:///managed/guide.pdf", "guide.pdf", "application/pdf", SharedChatAttachmentKind.Document),
            ),
            result.attachments,
        )
        assertEquals(
            listOf(
                SharedChatAttachmentFailure("unknown.bin", SharedChatAttachmentFailureKind.UnsupportedType),
                SharedChatAttachmentFailure("unreadable.mp4", SharedChatAttachmentFailureKind.ReadFailed),
            ),
            result.failures,
        )
    }

    @Test
    fun `an archive or an ambiguous MIME is never promoted by a misleading extension`() {
        val fixtures = listOf(
            Fixture("archive.txt", "application/zip"),
            Fixture("binary.pdf", "application/octet-stream"),
            Fixture("wildcard.png", "image/*"),
            Fixture("malformed.mp3", "audio/"),
            Fixture("unknown.pdf", null),
        )
        val result = prepareSharedChatAttachments(
            fixtures,
            metadata = { SharedChatAttachmentMetadata(it.name, it.mime) },
            copy = { error("Unsupported inputs must not be copied: ${it.name}") },
        )

        assertTrue(result.attachments.isEmpty())
        assertEquals(
            fixtures.map { SharedChatAttachmentFailure(it.name, SharedChatAttachmentFailureKind.UnsupportedType) },
            result.failures,
        )
    }

    @Test
    fun `supported document MIME and displayed name survive the managed path change`() {
        val input = Fixture("speaker notes.txt", "Text/Plain; charset=UTF-8")
        val result = prepareSharedChatAttachments(
            listOf(input),
            metadata = { SharedChatAttachmentMetadata(it.name, it.mime) },
            copy = { "file:///managed/random-id.txt" },
        )

        assertEquals(
            SharedChatAttachment(
                localUrl = "file:///managed/random-id.txt",
                fileName = "speaker notes.txt",
                mime = "text/plain",
                kind = SharedChatAttachmentKind.Document,
            ),
            result.attachments.single(),
        )
        assertTrue(result.failures.isEmpty())
    }
}
