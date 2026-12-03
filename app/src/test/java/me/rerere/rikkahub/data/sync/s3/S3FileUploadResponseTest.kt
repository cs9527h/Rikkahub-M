package me.rerere.rikkahub.data.sync.s3

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class S3FileUploadResponseTest {
    @get:Rule val folder = TemporaryFolder()

    // The OkHttp interceptor always returns locally without proceeding to network I/O.
    private fun client(code: Int, onUpload: () -> Unit): HttpClient = HttpClient(OkHttp) {
        engine {
            config {
                addInterceptor { chain ->
                    val request = chain.request()
                    assertEquals("PUT", request.method)
                    val buffer = Buffer()
                    requireNotNull(request.body).writeTo(buffer)
                    assertEquals("SYNTHETIC-BACKUP", buffer.readUtf8())
                    onUpload()
                    Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message("SYNTHETIC-REASON")
                        .body("SYNTHETIC-RESPONSE-BODY".toResponseBody())
                        .build()
                }
            }
        }
    }

    private val config = S3Config(
        endpoint = "https://storage.example.invalid",
        bucket = "synthetic",
        accessKeyId = "TEST-ONLY",
        secretAccessKey = "TEST-ONLY-PLACEHOLDER",
    )

    @Test fun filePutPreservesNonSuccessHttpStatusWithoutResponsePayload() = runBlocking {
        val file = folder.newFile("fixture.zip").apply { writeText("SYNTHETIC-BACKUP") }
        for (code in listOf(401, 403, 408, 507)) {
            var requests = 0
            val http = client(code) { requests++ }
            try {
                val result = S3Client(config, http).putObject("fixture.zip", file)
                val failure = result.exceptionOrNull() as? S3Exception
                assertNotNull(failure)
                assertEquals(code, failure?.statusCode)
                assertEquals("Failed to upload file: HTTP $code", failure?.message)
                assertEquals("", failure?.responseBody)
                assertEquals(1, requests)
            } finally {
                http.close()
            }
        }
    }

    @Test fun successDoesNotRequireAnEmptyResponseBody() = runBlocking {
        val file = folder.newFile("success.zip").apply { writeText("SYNTHETIC-BACKUP") }
        var requests = 0
        val http = client(200) { requests++ }
        try {
            assertTrue(S3Client(config, http).putObject("fixture.zip", file).isSuccess)
            assertEquals(1, requests)
        } finally {
            http.close()
        }
    }
}
