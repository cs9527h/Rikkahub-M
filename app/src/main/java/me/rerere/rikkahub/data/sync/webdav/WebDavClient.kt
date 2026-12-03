package me.rerere.rikkahub.data.sync.webdav

import android.util.Log
import android.util.Xml
import io.ktor.client.HttpClient
import io.ktor.client.request.basicAuth
import io.ktor.client.request.headers
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.HttpStatement
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.util.cio.readChannel
import io.ktor.utils.io.jvm.javaio.toInputStream
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.common.util.runCatchingCancellable
import me.rerere.rikkahub.data.datastore.WebDavConfig
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.StringReader
import java.net.URI
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

private const val TAG = "WebDavClient"

class WebDavClient(
    private val config: WebDavConfig,
    private val httpClient: HttpClient,
) {
    /** 只对断网、超时、429、5xx 这类瞬时失败重试；401/403/507 直接返回给界面 */
    private val retry = WebDavRetry()

    private fun WebDavConfig.buildUrl(vararg segments: String): String {
        val base = url.trimEnd('/')
        val pathSegments = listOfNotNull(
            path.takeIf { it.isNotBlank() }?.trim('/'),
            *segments.map { it.trim('/') }.toTypedArray()
        ).filter { it.isNotEmpty() }

        return if (pathSegments.isEmpty()) {
            base
        } else {
            "$base/${pathSegments.joinToString("/")}"
        }
    }

    suspend fun put(
        path: String,
        data: ByteArray,
        contentType: String = "application/octet-stream",
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val url = config.buildUrl(path)
            Log.d(TAG, "PUT: $url")

            retry.run {
                val response: HttpResponse = httpClient.request(url) {
                    method = HttpMethod.Put
                    basicAuth(config.username, config.password)
                    headers {
                        append("Content-Type", contentType)
                        append("Content-Length", data.size.toString())
                    }
                    setBody(data)
                }

                if (!response.status.isSuccess()) {
                    val errorBody = response.bodyAsText()
                    Log.e(TAG, "put failed: ${response.status}")
                    throw WebDavException("Failed to put: ${response.status}", response.status.value, errorBody)
                }
            }

            Log.d(TAG, "put success: $path")
            Unit
        }
    }

    suspend fun put(
        path: String,
        file: File,
        contentType: String = "application/octet-stream",
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val url = config.buildUrl(path)
            Log.d(TAG, "PUT (stream file): $url")

            retry.run {
                val response: HttpResponse = httpClient.request(url) {
                    method = HttpMethod.Put
                    basicAuth(config.username, config.password)
                    headers {
                        append("Content-Type", contentType)
                        append("Content-Length", file.length().toString())
                    }
                    // Stream file content to avoid loading the whole backup zip into heap.
                    setBody(file.readChannel())
                }

                if (!response.status.isSuccess()) {
                    val errorBody = response.bodyAsText()
                    Log.e(TAG, "put(file) failed: ${response.status}")
                    throw WebDavException("Failed to put file: ${response.status}", response.status.value, errorBody)
                }
            }

            Log.d(TAG, "put(file) success: $path (${file.length()} bytes)")
            Unit
        }
    }

    suspend fun get(path: String): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val url = config.buildUrl(path)
            Log.d(TAG, "GET: $url")

            retry.run {
                val response: HttpResponse = httpClient.request(url) {
                    method = HttpMethod.Get
                    basicAuth(config.username, config.password)
                }

                if (!response.status.isSuccess()) {
                    val errorBody = response.bodyAsText()
                    Log.e(TAG, "get failed: ${response.status}")
                    throw WebDavException("Failed to get: ${response.status}", response.status.value, errorBody)
                }

                val channel = response.bodyAsChannel()
                channel.toInputStream().use { it.readBytes() }
            }
        }
    }

    suspend fun downloadToFile(path: String, targetFile: File): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val url = config.buildUrl(path)
            Log.d(TAG, "GET (download to file): $url")

            retry.run { attempt ->
                // 上一次尝试可能已经写了半截文件：重试前必须清掉，
                // 否则断流重连后会把「旧内容 + 新内容」拼成一个看似完整的备份
                if (attempt > 1) {
                    targetFile.delete()
                }

                httpClient.prepareRequest(url) {
                    method = HttpMethod.Get
                    basicAuth(config.username, config.password)
                }.execute { response ->
                    if (!response.status.isSuccess()) {
                        val errorBody = response.bodyAsText()
                        Log.e(TAG, "downloadToFile failed: ${response.status}")
                        throw WebDavException(
                            "Failed to download: ${response.status}",
                            response.status.value,
                            errorBody
                        )
                    }

                    val channel = response.bodyAsChannel()
                    targetFile.outputStream().use { outputStream ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val bytesRead = channel.readAvailable(buffer)
                            // -1 才是流结束：只等 isClosedForRead 时若该标志没有置位，
                            // 这里会 100% CPU 空转到用户杀进程。
                            if (bytesRead < 0) break
                            if (bytesRead > 0) {
                                outputStream.write(buffer, 0, bytesRead)
                            } else if (channel.isClosedForRead) {
                                break
                            }
                        }
                    }
                    Log.d(TAG, "downloadToFile success: downloaded ${targetFile.length()} bytes")
                }
                Unit
            }
        }
    }

    suspend fun delete(path: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val url = config.buildUrl(path)
            Log.d(TAG, "DELETE: $url")

            retry.run {
                val response: HttpResponse = httpClient.request(url) {
                    method = HttpMethod.Delete
                    basicAuth(config.username, config.password)
                }

                if (!response.status.isSuccess()) {
                    val errorBody = response.bodyAsText()
                    Log.e(TAG, "delete failed: ${response.status}")
                    throw WebDavException("Failed to delete: ${response.status}", response.status.value, errorBody)
                }
            }

            Log.d(TAG, "delete success: $path")
            Unit
        }
    }

    suspend fun head(path: String): Result<WebDavResourceInfo> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val url = config.buildUrl(path)
            Log.d(TAG, "HEAD: $url")

            retry.run {
                val response: HttpResponse = httpClient.request(url) {
                    method = HttpMethod.Head
                    basicAuth(config.username, config.password)
                }

                if (!response.status.isSuccess()) {
                    throw WebDavException("Resource not found: ${response.status}", response.status.value, "")
                }

                WebDavResourceInfo(
                    href = path,
                    displayName = path.substringAfterLast("/"),
                    contentLength = response.headers["Content-Length"]?.toLongOrNull() ?: 0,
                    contentType = response.headers["Content-Type"] ?: "application/octet-stream",
                    lastModified = parseLastModified(response.headers["Last-Modified"]),
                    isCollection = false,
                )
            }
        }
    }

    suspend fun mkcol(path: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val url = config.buildUrl(path)
            Log.d(TAG, "MKCOL: $url")

            retry.run {
                val response: HttpResponse = httpClient.request(url) {
                    method = HttpMethod("MKCOL")
                    basicAuth(config.username, config.password)
                }

                // 201 Created or 405 Method Not Allowed (already exists) are acceptable
                if (!response.status.isSuccess() && response.status != HttpStatusCode.MethodNotAllowed) {
                    val errorBody = response.bodyAsText()
                    Log.e(TAG, "mkcol failed: ${response.status}")
                    throw WebDavException(
                        "Failed to create collection: ${response.status}",
                        response.status.value,
                        errorBody
                    )
                }
            }

            Log.d(TAG, "mkcol success: $path")
            Unit
        }
    }

    suspend fun propfind(
        path: String = "",
        depth: Int = 1,
    ): Result<List<WebDavResourceInfo>> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val url = config.buildUrl(path)
            Log.d(TAG, "PROPFIND: $url, depth: $depth")

            val propfindBody = """<?xml version="1.0" encoding="UTF-8"?>
                |<D:propfind xmlns:D="DAV:">
                |  <D:prop>
                |    <D:displayname/>
                |    <D:getcontentlength/>
                |    <D:getcontenttype/>
                |    <D:getlastmodified/>
                |    <D:resourcetype/>
                |  </D:prop>
                |</D:propfind>
            """.trimMargin()

            retry.run {
                val response: HttpResponse = httpClient.request(url) {
                    method = HttpMethod("PROPFIND")
                    basicAuth(config.username, config.password)
                    headers {
                        append("Content-Type", "application/xml; charset=utf-8")
                        append("Depth", depth.toString())
                    }
                    setBody(propfindBody)
                }

                if (!response.status.isSuccess() && response.status.value != 207) {
                    val errorBody = response.bodyAsText()
                    Log.e(TAG, "propfind failed: ${response.status}")
                    throw WebDavException("Failed to propfind: ${response.status}", response.status.value, errorBody)
                }

                val xmlBody = response.bodyAsText()
                parsePropfindResponse(xmlBody, url)
            }
        }
    }

    suspend fun exists(path: String): Boolean {
        return head(path).isSuccess
    }

    suspend fun ensureCollectionExists(path: String = ""): Result<Unit> = ensureWebDavCollection(
        probe = { propfind(path, depth = 0) },
        create = { mkcol(path) },
    )

    suspend fun list(path: String = ""): Result<List<WebDavResourceInfo>> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val result = propfind(path, depth = 1).getOrThrow()
            // RFC 4918 does not guarantee that the collection itself is first.
            excludeCurrentCollection(result, config.buildUrl(path))
        }
    }

    private fun parsePropfindResponse(xml: String, baseUrl: String): List<WebDavResourceInfo> {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))

        val resources = mutableListOf<WebDavResourceInfo>()
        var currentHref: String? = null
        var currentDisplayName: String? = null
        var currentContentLength: Long = 0
        var currentContentType: String? = null
        var currentLastModified: Instant? = null
        var currentIsCollection = false
        var currentTag: String? = null
        var inResponse = false

        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name.substringAfter(":")
                    when (currentTag) {
                        "response" -> {
                            inResponse = true
                            currentHref = null
                            currentDisplayName = null
                            currentContentLength = 0
                            currentContentType = null
                            currentLastModified = null
                            currentIsCollection = false
                        }
                        "collection" -> {
                            currentIsCollection = true
                        }
                    }
                }

                XmlPullParser.TEXT -> {
                    val text = parser.text?.trim() ?: ""
                    if (text.isNotEmpty() && inResponse) {
                        when (currentTag) {
                            "href" -> currentHref = text
                            "displayname" -> currentDisplayName = text
                            "getcontentlength" -> currentContentLength = text.toLongOrNull() ?: 0
                            "getcontenttype" -> currentContentType = text
                            "getlastmodified" -> currentLastModified = parseLastModified(text)
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    val tagName = parser.name.substringAfter(":")
                    if (tagName == "response" && currentHref != null) {
                        val displayName = currentDisplayName
                            ?: currentHref!!.trimEnd('/').substringAfterLast("/")

                        resources.add(
                            WebDavResourceInfo(
                                href = currentHref!!,
                                displayName = displayName,
                                contentLength = currentContentLength,
                                contentType = currentContentType ?: "application/octet-stream",
                                lastModified = currentLastModified,
                                isCollection = currentIsCollection,
                            )
                        )
                        inResponse = false
                    }
                    currentTag = null
                }
            }
            parser.next()
        }

        return resources
    }

    private fun parseLastModified(dateString: String?): Instant? {
        if (dateString.isNullOrBlank()) return null

        return try {
            // RFC 1123 format: "Tue, 15 Nov 1994 08:12:31 GMT"
            ZonedDateTime.parse(dateString, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
        } catch (e: Exception) {
            try {
                // RFC 850 format: "Tuesday, 15-Nov-94 08:12:31 GMT"
                ZonedDateTime.parse(dateString, DateTimeFormatter.ofPattern("EEEE, dd-MMM-yy HH:mm:ss zzz")).toInstant()
            } catch (e: Exception) {
                try {
                    // ISO 8601
                    Instant.parse(dateString)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to parse date: $dateString")
                    null
                }
            }
        }
    }
}

data class WebDavResourceInfo(
    val href: String,
    val displayName: String,
    val contentLength: Long,
    val contentType: String,
    val lastModified: Instant?,
    val isCollection: Boolean,
)

class WebDavException(
    message: String,
    val statusCode: Int,
    val responseBody: String,
) : Exception(message)

/** Only an explicit not-found response permits a follow-up write to create the collection. */
internal suspend fun ensureWebDavCollection(
    probe: suspend () -> Result<List<WebDavResourceInfo>>,
    create: suspend () -> Result<Unit>,
): Result<Unit> = runCatchingCancellable {
    val failure = probe().exceptionOrNull() ?: return@runCatchingCancellable
    if (failure is WebDavException && failure.statusCode == HttpStatusCode.NotFound.value) {
        create().getOrThrow()
    } else {
        throw failure
    }
}

/**
 * Removes only the collection being listed. WebDAV servers may put its response
 * anywhere in a multistatus result; drop(1) could discard a real backup.
 */
internal fun excludeCurrentCollection(
    resources: List<WebDavResourceInfo>,
    collectionUrl: String,
): List<WebDavResourceInfo> {
    fun rawPath(uri: String): String? = runCatching {
        URI(uri).rawPath.orEmpty().ifEmpty { "/" }.trimEnd('/').ifEmpty { "/" }
    }.getOrNull()
    val requested = rawPath(collectionUrl) ?: return resources
    return resources.filterNot { it.isCollection && rawPath(it.href) == requested }
}
