package me.rerere.ai.provider.providers.google

import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.util.Base64

internal enum class GoogleLocalMediaKind(val legacyMime: String) {
    AUDIO("audio/mp3"),
    VIDEO("video/mp4"),
}

internal data class GoogleLocalMedia(val mimeType: String, val base64: String)

/**
 * Inline audio/video already comes from local files. UI parts don't carry authoritative MIME;
 * recognize a few unambiguous container headers rather than trusting a filename or metadata.
 * Keep the previous provider defaults for other local files until their type is known.
 */
internal fun encodeGoogleLocalMedia(url: String, kind: GoogleLocalMediaKind): GoogleLocalMedia? =
    runCatching {
        require(url.startsWith("file://"))
        val file = File(URI(url))
        file.inputStream().buffered().use { input ->
            input.mark(16)
            val header = ByteArray(16)
            var size = 0
            while (size < header.size) {
                val read = input.read(header, size, header.size - size)
                if (read <= 0) break
                size += read
            }
            input.reset()
            fun has(offset: Int, marker: String): Boolean =
                offset + marker.length <= size && marker.indices.all {
                    header[offset + it].toInt() == marker[it].code
                }
            val mime = when (kind) {
                GoogleLocalMediaKind.AUDIO -> when {
                    has(0, "RIFF") && has(8, "WAVE") -> "audio/wav"
                    has(0, "fLaC") && size >= 8 && (header[4].toInt() and 0x7f) == 0 &&
                        has(5, "\u0000\u0000\u0022") -> "audio/flac"
                    else -> kind.legacyMime
                }
                GoogleLocalMediaKind.VIDEO -> {
                    val boxSize = (0..3).fold(0L) { acc, i -> (acc shl 8) or (header[i].toLong() and 0xff) }
                    if (size >= 16 && boxSize >= 16 && boxSize <= file.length() &&
                        has(4, "ftyp") && has(8, "qt  ")
                    ) {
                        "video/mov"
                    } else {
                        kind.legacyMime
                    }
                }
            }
            val output = ByteArrayOutputStream()
            Base64.getEncoder().wrap(output).use { input.copyTo(it) }
            GoogleLocalMedia(mime, output.toString(Charsets.ISO_8859_1.name()))
        }
    }.getOrNull()
