package me.rerere.rikkahub.data.sync.s3

import android.util.Log
import android.util.Xml
import io.ktor.client.HttpClient
import io.ktor.client.request.headers
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.isSuccess
import io.ktor.util.cio.readChannel
import io.ktor.utils.io.jvm.javaio.toInputStream
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.common.util.runCatchingCancellable
import me.rerere.rikkahub.data.sync.TransientRetry
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.security.MessageDigest
import java.time.Instant
import kotlin.time.Duration

private const val TAG = "S3Client"

class S3Client(
    private val config: S3Config,
    private val httpClient: HttpClient,
) {
    /** 只重试断网、超时、429、5xx；签名/鉴权/配额错误重试没有意义 */
    private val retry = TransientRetry(isTransient = { s3FailureOf(it).transient })

    suspend fun putObject(
        key: String,
        data: ByteArray,
        contentType: String = "application/octet-stream",
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val path = "/${key.trimStart('/')}"
            val signed = AwsSignatureV4.sign(
                config = config,
                method = "PUT",
                path = path,
                payload = data,
                contentType = contentType,
            )

            retry.run {
                val response: HttpResponse = httpClient.request(signed.url) {
                    method = HttpMethod.Put
                    headers {
                        signed.headers.forEach { (k, v) -> append(k, v) }
                    }
                    setBody(data)
                }

                if (!response.status.isSuccess()) {
                    val errorBody = response.bodyAsText()
                    Log.e(TAG, "putObject failed: ${response.status}")
                    throw S3Exception(
                        message = "Failed to put object: ${response.status}",
                        responseBody = errorBody,
                        statusCode = response.status.value
                    )
                }
            }

            Log.d(TAG, "putObject success: $key")
            Unit
        }
    }

    suspend fun putObject(
        key: String,
        file: File,
        contentType: String = "application/octet-stream",
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val path = "/${key.trimStart('/')}"
            val fileSha256 = file.sha256Hex()
            val signed = AwsSignatureV4.sign(
                config = config,
                method = "PUT",
                path = path,
                payloadHash = fileSha256,
                contentLength = file.length(),
                contentType = contentType,
            )

            retry.run {
                httpClient.prepareRequest(signed.url) {
                    method = HttpMethod.Put
                    headers {
                        signed.headers.forEach { (k, v) -> append(k, v) }
                    }
                    // Stream large files to avoid loading backup archives into heap.
                    setBody(file.readChannel())
                }.execute { response ->
                    // A PUT does not need a response body. Avoid buffering server error pages or
                    // letting a body-read timeout replace a status code we already received.
                    val status = response.status
                    if (!status.isSuccess()) {
                        throw S3Exception(
                            message = "Failed to upload file: HTTP ${status.value}",
                            responseBody = "",
                            statusCode = status.value,
                        )
                    }
                }
            }
        }
    }

    suspend fun getObject(key: String): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val path = "/${key.trimStart('/')}"
            val signed = AwsSignatureV4.sign(
                config = config,
                method = "GET",
                path = path,
            )

            retry.run {
                val response: HttpResponse = httpClient.request(signed.url) {
                    method = HttpMethod.Get
                    headers {
                        signed.headers.forEach { (k, v) -> append(k, v) }
                    }
                }

                if (!response.status.isSuccess()) {
                    val errorBody = response.bodyAsText()
                    Log.e(TAG, "getObject failed: ${response.status}")
                    throw S3Exception(
                        message = "Failed to get object: ${response.status}",
                        responseBody = errorBody,
                        statusCode = response.status.value
                    )
                }

                val channel = response.bodyAsChannel()
                channel.toInputStream().use { it.readBytes() }
            }
        }
    }

    suspend fun downloadObjectToFile(key: String, targetFile: File): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val path = "/${key.trimStart('/')}"
            val signed = AwsSignatureV4.sign(
                config = config,
                method = "GET",
                path = path,
            )

            Log.d(TAG, "GET (download to file): $key")

            // 先写同目录下的临时文件，完整收到后再原子改名。中途失败只删临时文件，
            // 目标文件里的旧备份不会被半截内容覆盖。
            val staging = File(
                targetFile.parentFile ?: targetFile,
                "${targetFile.name}.tmp-${System.nanoTime()}",
            )
            try {
                retry.run { attempt ->
                    // 上一次尝试可能写了半截临时文件，重试前清掉，避免把截断的备份当成完整文件
                    if (attempt > 1) {
                        staging.delete()
                    }

                    httpClient.prepareRequest(signed.url) {
                        method = HttpMethod.Get
                        headers {
                            signed.headers.forEach { (k, v) -> append(k, v) }
                        }
                    }.execute { response ->
                        if (!response.status.isSuccess()) {
                            val errorBody = response.bodyAsText()
                            Log.e(TAG, "downloadObjectToFile failed: ${response.status}")
                            throw S3Exception(
                                message = "Failed to download object: ${response.status}",
                                responseBody = errorBody,
                                statusCode = response.status.value
                            )
                        }

                        try {
                            response.bodyAsChannel().toInputStream().use { input ->
                                staging.outputStream().use { output ->
                                    input.copyTo(output)
                                }
                            }
                        } catch (failure: IOException) {
                            throw S3LocalWriteException(failure)
                        }
                    }
                    Unit
                }
                if (!staging.renameTo(targetFile)) {
                    throw S3LocalWriteException(IOException("Could not replace ${targetFile.name} after download"))
                }
                Log.d(TAG, "downloadObjectToFile success: downloaded ${targetFile.length()} bytes")
            } catch (failure: Throwable) {
                staging.delete()
                throw failure
            }
            // Log.d 返回 Int：块尾不留 Unit 会让 runCatchingCancellable 推成 Result<Int>，
            // 与声明的 Result<Unit> 冲突（编译错误：Return type mismatch）。
            Unit
        }
    }

    suspend fun deleteObject(key: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val path = "/${key.trimStart('/')}"
            val signed = AwsSignatureV4.sign(
                config = config,
                method = "DELETE",
                path = path,
            )

            val response: HttpResponse = httpClient.request(signed.url) {
                method = HttpMethod.Delete
                headers {
                    signed.headers.forEach { (k, v) -> append(k, v) }
                }
            }

            if (!response.status.isSuccess()) {
                val errorBody = response.bodyAsText()
                Log.e(TAG, "deleteObject failed: ${response.status}")
                throw S3Exception("Failed to delete object: ${response.status}", errorBody)
            }

            Log.d(TAG, "deleteObject success: $key")
            Unit
        }
    }

    suspend fun headObject(key: String): Result<S3ObjectMetadata> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val path = "/${key.trimStart('/')}"
            val signed = AwsSignatureV4.sign(
                config = config,
                method = "HEAD",
                path = path,
            )

            val response: HttpResponse = httpClient.request(signed.url) {
                method = HttpMethod.Head
                headers {
                    signed.headers.forEach { (k, v) -> append(k, v) }
                }
            }

            if (!response.status.isSuccess()) {
                throw S3Exception("Object not found: ${response.status}", "")
            }

            S3ObjectMetadata(
                key = key,
                size = response.headers["content-length"]?.toLongOrNull() ?: 0,
                contentType = response.headers["content-type"] ?: "application/octet-stream",
                etag = response.headers["etag"]?.trim('"'),
                lastModified = response.headers["last-modified"],
            )
        }
    }

    suspend fun listObjects(
        prefix: String = "",
        delimiter: String = "",
        maxKeys: Int = 1000,
        continuationToken: String? = null,
    ): Result<S3ListResult> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val queryParams = mutableMapOf(
                "list-type" to "2",
                "max-keys" to maxKeys.toString(),
            )
            if (prefix.isNotEmpty()) queryParams["prefix"] = prefix
            if (delimiter.isNotEmpty()) queryParams["delimiter"] = delimiter
            continuationToken?.let { queryParams["continuation-token"] = it }

            val signed = AwsSignatureV4.sign(
                config = config,
                method = "GET",
                path = "/",
                queryParams = queryParams,
            )

            val response: HttpResponse = httpClient.request(signed.url) {
                method = HttpMethod.Get
                headers {
                    signed.headers.forEach { (k, v) -> append(k, v) }
                }
            }

            if (!response.status.isSuccess()) {
                val errorBody = response.bodyAsText()
                Log.e(TAG, "listObjects failed: ${response.status}")
                throw S3Exception("Failed to list objects: ${response.status}", errorBody)
            }

            val xmlBody = response.bodyAsText()
            parseListObjectsResponse(xmlBody)
        }
    }

    suspend fun objectExists(key: String): Boolean {
        return headObject(key).isSuccess
    }

    fun getPublicUrl(key: String): String {
        val path = "/${key.trimStart('/')}"
        return if (config.pathStyle) {
            "${config.endpoint.trimEnd('/')}/${config.bucket}$path"
        } else {
            val scheme = if (config.isHttps) "https://" else "http://"
            "$scheme${config.bucket}.${config.host}$path"
        }
    }

    /**
     * 带签名的临时下载地址，桶不需要公开读取。[expires] 最长 7 天。
     */
    fun presignGetUrl(key: String, expires: Duration): String {
        return AwsSignatureV4.presignGetUrl(
            config = config,
            path = "/${key.trimStart('/')}",
            expires = expires,
        )
    }

    private fun File.sha256Hex(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun parseListObjectsResponse(xml: String): S3ListResult {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))

        val objects = mutableListOf<S3Object>()
        val commonPrefixes = mutableListOf<String>()
        var isTruncated = false
        var nextContinuationToken: String? = null
        var keyCount = 0

        var currentKey: String? = null
        var currentSize: Long = 0
        var currentEtag: String? = null
        var currentLastModified: Instant? = null
        var currentStorageClass: String? = null
        var currentPrefix: String? = null

        var inContents = false
        var inCommonPrefixes = false
        var currentTag: String? = null

        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name
                    when (parser.name) {
                        "Contents" -> {
                            inContents = true
                            currentKey = null
                            currentSize = 0
                            currentEtag = null
                            currentLastModified = null
                            currentStorageClass = null
                        }

                        "CommonPrefixes" -> {
                            inCommonPrefixes = true
                            currentPrefix = null
                        }
                    }
                }

                XmlPullParser.TEXT -> {
                    val text = parser.text?.trim() ?: ""
                    if (text.isNotEmpty()) {
                        when {
                            inContents -> {
                                when (currentTag) {
                                    "Key" -> currentKey = text
                                    "Size" -> currentSize = text.toLongOrNull() ?: 0
                                    "ETag" -> currentEtag = text.trim('"')
                                    "LastModified" -> currentLastModified =
                                        runCatching { Instant.parse(text) }.getOrNull()

                                    "StorageClass" -> currentStorageClass = text
                                }
                            }

                            inCommonPrefixes -> {
                                if (currentTag == "Prefix") currentPrefix = text
                            }

                            else -> {
                                when (currentTag) {
                                    "IsTruncated" -> isTruncated = text.toBoolean()
                                    "NextContinuationToken" -> nextContinuationToken = text
                                    "KeyCount" -> keyCount = text.toIntOrNull() ?: 0
                                }
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "Contents" -> {
                            currentKey?.let { key ->
                                objects.add(
                                    S3Object(
                                        key = key,
                                        size = currentSize,
                                        etag = currentEtag,
                                        lastModified = currentLastModified,
                                        storageClass = currentStorageClass,
                                    )
                                )
                            }
                            inContents = false
                        }

                        "CommonPrefixes" -> {
                            currentPrefix?.let { commonPrefixes.add(it) }
                            inCommonPrefixes = false
                        }
                    }
                    currentTag = null
                }
            }
            parser.next()
        }

        return S3ListResult(
            objects = objects,
            commonPrefixes = commonPrefixes,
            isTruncated = isTruncated,
            nextContinuationToken = nextContinuationToken,
            keyCount = if (keyCount > 0) keyCount else objects.size,
        )
    }
}

data class S3Object(
    val key: String,
    val size: Long,
    val etag: String?,
    val lastModified: Instant?,
    val storageClass: String?,
)

data class S3ObjectMetadata(
    val key: String,
    val size: Long,
    val contentType: String,
    val etag: String?,
    val lastModified: String?,
)

data class S3ListResult(
    val objects: List<S3Object>,
    val commonPrefixes: List<String>,
    val isTruncated: Boolean,
    val nextContinuationToken: String?,
    val keyCount: Int,
)

class S3Exception(
    message: String,
    val responseBody: String,
    val statusCode: Int? = null,
) : Exception(message)
