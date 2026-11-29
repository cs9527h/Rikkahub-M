package me.rerere.telemetry

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 上报体。字段少是设计目标：多一个字段就多一分隐私负担。 */
@Serializable
data class PingPayload(
    @SerialName("install_id") val installId: String,
    @SerialName("app_version") val appVersion: String,
    @SerialName("sdk_major") val sdkMajor: Int,
    @SerialName("active_date") val activeDate: String,
    @SerialName("delete_token") val deleteToken: String,
)

@Serializable
data class DeletePayload(
    @SerialName("install_id") val installId: String,
    @SerialName("delete_token") val deleteToken: String,
)

data class HttpReply(
    val code: Int,
    val body: String? = null,
    val retryAfterSeconds: Long? = null,
)

interface TelemetryTransport {
    /** 网络失败抛 IOException；HTTP 状态码照实返回，由调用方决定策略。 */
    suspend fun post(url: String, body: String): HttpReply

    suspend fun get(url: String): HttpReply
}

class OkHttpTelemetryTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false) // 重定向可能把 https 降到 http，直接不跟
        .followSslRedirects(false)
        .build(),
) : TelemetryTransport {
    private val json = Json { encodeDefaults = true }
    private val mediaType = "application/json; charset=utf-8".toMediaType()

    override suspend fun post(url: String, body: String): HttpReply = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .post(body.toRequestBody(mediaType))
            .header("Accept", "application/json")
            .build()
        execute(request)
    }

    override suspend fun get(url: String): HttpReply = withContext(Dispatchers.IO) {
        execute(Request.Builder().url(url).get().build())
    }

    private fun execute(request: Request): HttpReply {
        client.newCall(request).execute().use { response ->
            val retryAfter = response.header("Retry-After")?.toLongOrNull()
            // 响应体只在配置拉取时用得上，且有上限，避免被服务端喂大包。
            // 手写循环而不是 readNBytes：后者 API 33 才有，而模块 minSdk 是 26。
            val body = if (response.isSuccessful) {
                response.body?.byteStream()?.use { stream ->
                    val buffer = ByteArray(MAX_BODY_BYTES)
                    var total = 0
                    while (total < buffer.size) {
                        val read = stream.read(buffer, total, buffer.size - total)
                        if (read <= 0) break
                        total += read
                    }
                    String(buffer, 0, total, Charsets.UTF_8)
                }
            } else {
                null
            }
            return HttpReply(response.code, body, retryAfter)
        }
    }

    fun encode(payload: PingPayload): String = json.encodeToString(PingPayload.serializer(), payload)

    companion object {
        const val MAX_BODY_BYTES = 64 * 1024
    }
}

/** 测试与"完全不上报"场景用。 */
class NoopTelemetryTransport : TelemetryTransport {
    override suspend fun post(url: String, body: String): HttpReply =
        throw IOException("telemetry transport disabled")

    override suspend fun get(url: String): HttpReply =
        throw IOException("telemetry transport disabled")
}
