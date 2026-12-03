package me.rerere.rikkahub.web.routes

import android.content.Context
import androidx.core.net.toUri
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondOutputStream
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.utils.io.readAvailable
import me.rerere.rikkahub.data.db.entity.ManagedFileEntity
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.files.saveUploadFromBytes
import me.rerere.rikkahub.web.BadRequestException
import me.rerere.rikkahub.web.NotFoundException
import me.rerere.rikkahub.web.WebRequestPathGuard
import me.rerere.rikkahub.web.isTraversalSafeRelativePath
import me.rerere.rikkahub.web.orThrow
import me.rerere.rikkahub.web.resolveWebFile
import me.rerere.rikkahub.web.userFileResponse
import me.rerere.rikkahub.web.webContentTypeFor
import me.rerere.rikkahub.web.dto.UploadFilesResponseDto
import me.rerere.rikkahub.web.dto.UploadedFileDto
import java.io.ByteArrayOutputStream
import java.io.File

private const val MAX_UPLOAD_FILE_SIZE_BYTES = 20 * 1024 * 1024 // 20 MB
private const val MAX_UPLOAD_FILES = 20
private const val MAX_UPLOAD_TOTAL_BYTES = 64L * 1024 * 1024 // 64 MB

fun Route.filesRoutes(
    filesManager: FilesManager,
    context: Context
) {
    route("/files") {
        // POST /api/files/upload - Upload files
        post("/upload") {
            val multipart = call.receiveMultipart(formFieldLimit = 1024L * 1024)
            val uploadedFiles = mutableListOf<UploadedFileDto>()
            var totalBytes = 0L
            var partCount = 0

            while (true) {
                val part = multipart.readPart() ?: break
                partCount += 1
                try {
                    if (partCount > MAX_UPLOAD_FILES) {
                        throw BadRequestException("Too many files: max $MAX_UPLOAD_FILES")
                    }
                    when (part) {
                        is PartData.FileItem -> {
                            val originalFileName = part.originalFileName
                                ?.takeIf { it.isNotBlank() }
                                ?: "file"
                            val displayName = sanitizeDisplayName(originalFileName)
                            val mimeType = part.contentType?.toString() ?: "application/octet-stream"
                            // 单片 20MB 之外还要有总量上限，否则一次请求多片就能把堆内存打满。
                            val remaining = MAX_UPLOAD_TOTAL_BYTES - totalBytes
                            if (remaining <= 0) {
                                throw BadRequestException(
                                    "Upload too large: max ${MAX_UPLOAD_TOTAL_BYTES / (1024 * 1024)} MB"
                                )
                            }
                            val bytes = readPartBytes(
                                part,
                                remaining.coerceAtMost(MAX_UPLOAD_FILE_SIZE_BYTES.toLong()).toInt(),
                            )
                            totalBytes += bytes.size
                            if (bytes.isEmpty()) {
                                throw BadRequestException("Uploaded file is empty")
                            }

                            val entity = filesManager.saveUploadFromBytes(
                                bytes = bytes,
                                displayName = displayName,
                                mimeType = mimeType,
                            )
                            uploadedFiles.add(entity.toUploadedFileDto(filesManager))
                        }

                        else -> {
                            // Ignore non-file fields.
                        }
                    }
                } finally {
                    part.dispose()
                }
            }

            if (uploadedFiles.isEmpty()) {
                throw BadRequestException("No files uploaded")
            }

            call.respond(
                status = HttpStatusCode.Created,
                message = UploadFilesResponseDto(files = uploadedFiles)
            )
        }

        // DELETE /api/files/{id} - Delete uploaded file
        delete("/{id}") {
            val idParam = call.pathParameters["id"]
                ?: throw BadRequestException("Missing file id")
            val id = idParam.toLongOrNull()
                ?: throw BadRequestException("Invalid file id")

            val deleted = filesManager.delete(id, deleteFromDisk = true)
            if (!deleted) {
                throw NotFoundException("File not found")
            }

            call.respond(HttpStatusCode.OK, mapOf("status" to "deleted"))
        }

        // GET /api/files/id/{id} - Get file by ID
        get("/id/{id}") {
            val idParam = call.pathParameters["id"]
                ?: throw BadRequestException("Missing file id")
            val id = idParam.toLongOrNull()
                ?: throw BadRequestException("Invalid file id")

            val entity = filesManager.get(id)
                ?: throw NotFoundException("File not found")

            val file = filesManager.getFile(entity)
            if (!file.exists()) {
                throw NotFoundException("File not found on disk")
            }

            call.respondUserFile(file, entity.mimeType, entity.displayName)
        }

        // GET /api/files/path/{...} - Get file by relative path
        get("/path/{path...}") {
            val relativePath = call.pathParameters.getAll("path")?.joinToString("/")

            // 越权与不存在合并成同一个结果：resolveWebFile 只回 Serveable / Rejected，
            // orThrow 把 Rejected 映射成与「文件不存在」完全一致的 404。
            // 分层校验（穿越写法 / 多轮解码 / 顶层目录白名单 / 规范化符号链接）都在
            // WebPathSafety + WebRequestPathGuard 里，JVM 单测可覆盖，不必起 Ktor 或依赖 Android。
            val file = resolveWebFile(context.filesDir, relativePath).orThrow()

            // Use managed file MIME type first because on-disk file names are UUID-only.
            val managedFileMime = relativePath?.let { filesManager.getByRelativePath(it)?.mimeType }
            call.respondUserFile(file, webContentTypeFor(file.name, managedFileMime), file.name)
        }
    }
}

// GET /api/assets/{...} - Get file from app assets
fun Route.assetsRoutes(context: Context) {
    route("/assets") {
        get("/{path...}") {
            val relativePath = call.pathParameters.getAll("path")?.joinToString("/")
                ?: throw BadRequestException("Missing asset path")

            // assets 是打包进 APK 的公开资源，没有 filesDir 那种越权面；这里只挡形态：
            // 基础校验（`..` 段与绝对路径）之外，再挡 `%2e%2e`/反斜杠/控制字符这类会被
            // AssetManager 当成另一条路径的写法。
            val unsafeShape = !isTraversalSafeRelativePath(relativePath) ||
                WebRequestPathGuard.isTraversalBearing(relativePath)
            if (unsafeShape) {
                throw BadRequestException("Invalid asset path")
            }

            val contentType = when (relativePath.substringAfterLast('.').lowercase()) {
                "jpg", "jpeg" -> ContentType.Image.JPEG
                "png" -> ContentType.Image.PNG
                "gif" -> ContentType.Image.GIF
                "webp" -> ContentType("image", "webp")
                "svg" -> ContentType.Image.SVG
                "json" -> ContentType.Application.Json
                "html" -> ContentType.Text.Html
                "txt" -> ContentType.Text.Plain
                else -> ContentType.Application.OctetStream
            }

            me.rerere.rikkahub.web.respondAsset(
                open = { context.assets.open(relativePath) },
                onOpenFailure = { throw NotFoundException("Asset not found") },
            ) { inputStream ->
                call.response.header("Content-Type", contentType.toString())
                call.respondOutputStream { inputStream.copyTo(this) }
            }
        }
    }
}

private suspend fun readPartBytes(part: PartData.FileItem, maxBytes: Int): ByteArray {
    val input = part.provider()
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var totalBytes = 0

    while (true) {
        val read = input.readAvailable(buffer, 0, buffer.size)
        if (read <= 0) break

        totalBytes += read
        if (totalBytes > maxBytes) {
            throw BadRequestException("File too large: max ${maxBytes / (1024 * 1024)} MB")
        }

        output.write(buffer, 0, read)
    }

    return output.toByteArray()
}

private fun sanitizeDisplayName(fileName: String): String {
    val normalized = fileName.substringAfterLast('/').substringAfterLast('\\')
    return normalized
        .replace(Regex("[\\u0000-\\u001F\\u007F]"), "")
        .ifBlank { "file" }
}

private fun ManagedFileEntity.toUploadedFileDto(filesManager: FilesManager) = UploadedFileDto(
    id = id,
    url = filesManager.getFile(this).toUri().toString(),
    fileName = displayName,
    mime = mimeType,
    size = sizeBytes,
)

private suspend fun ApplicationCall.respondUserFile(file: File, contentType: String, fileName: String) {
    val headers = userFileResponse(contentType, fileName)
    response.header("X-Content-Type-Options", "nosniff")
    response.header(HttpHeaders.ContentType, headers.contentType)
    response.header(HttpHeaders.ContentDisposition, "${headers.disposition}; filename=\"${headers.fileName}\"")
    respondFile(file)
}
