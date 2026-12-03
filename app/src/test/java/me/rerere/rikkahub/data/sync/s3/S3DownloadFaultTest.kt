package me.rerere.rikkahub.data.sync.s3

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * RM-047：S3 下载侧的故障语义。
 *
 * 上传侧已有 `S3FileUploadResponseTest`；下载走的是另一条 `prepareRequest` 流式路径，
 * 重试次数、状态码保留、失败时不覆盖本地文件都必须单独验证，不能拿上传用例代替。
 */
class S3DownloadFaultTest {
    @get:Rule val folder = TemporaryFolder()

    private val config = S3Config(
        endpoint = "https://storage.example.invalid",
        bucket = "synthetic",
        accessKeyId = "TEST-ONLY",
        secretAccessKey = "TEST-ONLY-PLACEHOLDER",
    )

    private fun client(
        statuses: List<Int>,
        onRequest: () -> Unit = {},
        body: ByteArray = "SYNTHETIC-BACKUP".toByteArray(),
        failFirst: Int = 0,
    ): HttpClient = HttpClient(OkHttp) {
        engine {
            config {
                var index = 0
                addInterceptor { chain ->
                    val request = chain.request()
                    assertEquals("GET", request.method)
                    val attempt = index
                    index++
                    onRequest()
                    if (attempt < failFirst) {
                        throw java.io.IOException("synthetic offline")
                    }
                    val code = statuses[minOf(attempt, statuses.lastIndex)]
                    Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message("SYNTHETIC-REASON")
                        .body((if (code == 200) body else ByteArray(0)).toResponseBody())
                        .build()
                }
            }
        }
    }

    @Test
    fun downloadRetriesTransientStatusThenWritesTheCompleteObject() = runBlocking {
        val target = folder.newFile("retry.zip").apply { writeText("STALE") }
        var requests = 0
        val http = client(listOf(503, 408, 200), onRequest = { requests++ })
        try {
            val result = S3Client(config, http).downloadObjectToFile("fixture.zip", target)
            assertTrue("503/408 后应重试成功，实际 $result", result.isSuccess)
            assertEquals(3, requests)
            assertEquals("SYNTHETIC-BACKUP", target.readText())
        } finally {
            http.close()
        }
    }

    @Test
    fun downloadRetriesTransportFailureThenWritesTheCompleteObject() = runBlocking {
        val target = folder.newFile("offline.zip").apply { writeText("STALE") }
        var requests = 0
        val http = client(listOf(200), onRequest = { requests++ }, failFirst = 1)
        try {
            val result = S3Client(config, http).downloadObjectToFile("fixture.zip", target)
            assertTrue("断网一次后应重试成功，实际 $result", result.isSuccess)
            assertEquals(2, requests)
            assertEquals("SYNTHETIC-BACKUP", target.readText())
        } finally {
            http.close()
        }
    }

    @Test
    fun permanentAuthAndQuotaFailuresAreNotRetriedAndDoNotReplaceTheFile() = runBlocking {
        for (code in listOf(401, 403, 507)) {
            val target = folder.newFile("permanent-$code.zip").apply { writeText("ORIGINAL") }
            var requests = 0
            val http = client(listOf(code), onRequest = { requests++ })
            try {
                val result = S3Client(config, http).downloadObjectToFile("fixture.zip", target)
                val failure = result.exceptionOrNull() as? S3Exception
                assertNotNull("HTTP $code 必须带状态码失败", failure)
                assertEquals(code, failure?.statusCode)
                assertEquals("HTTP $code 不应重试", 1, requests)
                assertEquals("永久失败不能覆盖本地文件", "ORIGINAL", target.readText())
            } finally {
                http.close()
            }
        }
    }

    @Test
    fun getObjectKeepsTheStatusInsteadOfCollapsingIntoAnIoFailure() = runBlocking {
        val http = client(listOf(403))
        try {
            val failure = S3Client(config, http).getObject("fixture.zip").exceptionOrNull() as? S3Exception
            assertEquals(403, failure?.statusCode)
        } finally {
            http.close()
        }
    }
}
