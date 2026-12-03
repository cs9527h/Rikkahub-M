package me.rerere.rikkahub.data.files

import me.rerere.rikkahub.utils.isAllowedFileType

internal enum class SharedChatAttachmentKind { Image, Audio, Video, Document }

internal data class SharedChatAttachmentMetadata(val fileName: String, val mime: String?)

internal data class SharedChatAttachment(
    val localUrl: String,
    val fileName: String,
    val mime: String,
    val kind: SharedChatAttachmentKind,
)

internal enum class SharedChatAttachmentFailureKind { UnsupportedType, ReadFailed }

internal data class SharedChatAttachmentFailure(val fileName: String, val kind: SharedChatAttachmentFailureKind)

internal data class SharedChatAttachmentBatch(
    val attachments: List<SharedChatAttachment>,
    val failures: List<SharedChatAttachmentFailure>,
)

private val specificMime = Regex("""[a-z0-9][a-z0-9!#$&^_.+-]*/[a-z0-9][a-z0-9!#$&^_.+-]*""")

/** Validate, copy, and associate metadata one URI at a time; a skipped URI cannot shift the next item's type. */
internal fun <T> prepareSharedChatAttachments(
    sources: List<T>,
    metadata: (T) -> SharedChatAttachmentMetadata,
    copy: (T) -> String?,
): SharedChatAttachmentBatch {
    val attachments = mutableListOf<SharedChatAttachment>()
    val failures = mutableListOf<SharedChatAttachmentFailure>()
    sources.forEach { source ->
        val (name, reportedMime) = metadata(source)
        val mime = reportedMime?.substringBefore(';')?.trim()?.lowercase()?.takeIf(specificMime::matches)
        val kind = when {
            mime == null -> null
            mime.startsWith("image/") -> SharedChatAttachmentKind.Image
            mime.startsWith("audio/") -> SharedChatAttachmentKind.Audio
            mime.startsWith("video/") -> SharedChatAttachmentKind.Video
            // Unlike the manually selected document picker, do not infer a specific type from a shared filename.
            // In particular an unknown or archived payload named *.txt must not be parsed as text.
            isAllowedFileType("", mime) -> SharedChatAttachmentKind.Document
            else -> null
        }
        if (mime == null || kind == null) {
            failures.add(SharedChatAttachmentFailure(name, SharedChatAttachmentFailureKind.UnsupportedType))
            return@forEach
        }
        val local = copy(source)
        if (local == null) {
            failures.add(SharedChatAttachmentFailure(name, SharedChatAttachmentFailureKind.ReadFailed))
            return@forEach
        }
        attachments.add(SharedChatAttachment(local, name, mime, kind))
    }
    return SharedChatAttachmentBatch(attachments, failures)
}
