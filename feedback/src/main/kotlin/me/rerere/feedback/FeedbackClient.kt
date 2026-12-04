package me.rerere.feedback

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.buffer
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/**
 * 帮助与反馈的 HTTP 客户端。
 *
 * 只依赖 OkHttp + kotlinx.serialization，不依赖 Android，因此可以跑真实 JVM 契约测试。
 * 所有响应都必须来自真实服务端：这里没有任何本地假数据分支，失败就是失败。
 */
class FeedbackClient(
    serverBase: String,
    private val credential: () -> String?,
    private val http: OkHttpClient = defaultHttp(),
) {
    /** 例如 `https://8.133.167.195/feedback`；尾部斜杠会被去掉。 */
    val base: String = serverBase.trimEnd('/')
    private val api = "$base/v1"
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    /** 服务端返回的是站内相对路径，图片要拼回同一个前缀再请求。 */
    fun absoluteUrl(relative: String): String =
        if (relative.startsWith("http")) relative else base + relative

    // ------------------------------------------------------------ 身份

    suspend fun createSession(): SessionCreated =
        json.decodeFromString(postJson("$api/session", "{}"))

    suspend fun restoreSession(credentialText: String): RestoreResult =
        json.decodeFromString(
            postJson("$api/session/restore", """{"credential":${quote(credentialText)}}""")
        )

    // ------------------------------------------------------------ 公开内容

    suspend fun policy(): FeedbackPolicy = json.decodeFromString(get("$api/policy"))

    suspend fun announcements(page: Int = 1, size: Int = 20, kind: String? = null): AnnouncementPage {
        val query = buildString {
            append("?page=$page&size=$size")
            if (!kind.isNullOrBlank()) append("&kind=$kind")
        }
        return json.decodeFromString(get("$api/announcements$query"))
    }

    suspend fun publicFeed(
        page: Int = 1,
        size: Int = 10,
        query: String? = null,
        type: FeedbackType? = null,
        status: FeedbackStatus? = null,
        sort: String = "latest",
    ): FeedbackPage = json.decodeFromString(
        get("$api/feedback${feedQuery("public", page, size, query, type, status, sort)}")
    )

    suspend fun myFeed(
        page: Int = 1,
        size: Int = 10,
        query: String? = null,
        type: FeedbackType? = null,
        status: FeedbackStatus? = null,
    ): FeedbackPage = json.decodeFromString(
        get("$api/feedback${feedQuery("mine", page, size, query, type, status, "latest")}", auth = true)
    )

    suspend fun detail(no: String): FeedbackItem =
        json.decodeFromString(get("$api/feedback/$no", auth = true))

    // ------------------------------------------------------------ 提交与交流

    suspend fun submit(request: SubmitRequest, onProgress: (Float) -> Unit = {}): FeedbackItem {
        val builder = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("type", request.type.api)
            .addFormDataPart("title", request.title)
            .addFormDataPart("body", request.body)
            .addFormDataPart("visibility", request.visibility.api)
        request.contact?.takeIf { it.isNotBlank() }?.let { builder.addFormDataPart("contact", it) }
        request.diagnosticsJson?.let { builder.addFormDataPart("diagnostics", it) }
        request.images.forEachIndexed { index, image ->
            builder.addFormDataPart(
                "images",
                image.fileName.ifBlank { "shot$index.jpg" },
                image.bytes.toRequestBody(image.mime.toMediaType()),
            )
        }
        val multipart = builder.build()
        val total = multipart.contentLength().coerceAtLeast(1)
        val body = object : RequestBody() {
            // 必须带 multipart 的 boundary，否则服务端无法解析表单
            override fun contentType() = multipart.contentType()
            override fun contentLength(): Long = total

            // 上传进度按真实写入字节回报；失败会直接抛 IOException，不会假装成功
            override fun writeTo(sink: BufferedSink) {
                val counting = object : okio.ForwardingSink(sink) {
                    var written = 0L
                    override fun write(source: okio.Buffer, byteCount: Long) {
                        super.write(source, byteCount)
                        written += byteCount
                        onProgress((written.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
                val buffered = counting.buffer()
                multipart.writeTo(buffered)
                buffered.flush() // 必须 flush：否则缓冲里的字节不会真正写出去
                onProgress(1f)
            }
        }
        val httpRequest = Request.Builder()
            .url("$api/feedback")
            .header("X-Feedback-Token", credential().orEmpty())
            .post(body)
            .build()
        return json.decodeFromString(execute(httpRequest))
    }

    suspend fun addMessage(no: String, body: String) {
        postJson("$api/feedback/$no/messages", """{"body":${quote(body)}}""", auth = true)
    }

    /** 申请公开展示（进入审核）或撤回。 */
    suspend fun setPublic(no: String, request: Boolean) {
        postJson(
            "$api/feedback/$no/public",
            """{"action":"${if (request) "request" else "withdraw"}"}""",
            auth = true,
        )
    }

    suspend fun delete(no: String) {
        deleteCall("$api/feedback/$no", auth = true)
    }

    suspend fun report(no: String, reason: String = "") {
        postJson("$api/feedback/$no/report", """{"reason":${quote(reason)}}""")
    }

    suspend fun markHelpful(no: String) {
        postJson("$api/feedback/$no/helpful", "{}")
    }

    /** 附件走鉴权接口下载：私密图片只有本人凭证能取，公开图片才允许匿名缓存。 */
    suspend fun downloadImage(relativeUrl: String): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(absoluteUrl(relativeUrl))
            .header("X-Feedback-Token", credential().orEmpty())
            .get()
            .build()
        try {
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw errorFor(response.code, response.body.string())
                response.body.bytes()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: FeedbackException) {
            throw error
        } catch (error: IOException) {
            throw FeedbackException(FeedbackException.Kind.NETWORK, "图片下载失败")
        }
    }

    // ------------------------------------------------------------ 管理（共用 #638 令牌）

    suspend fun adminStats(): AdminStats = json.decodeFromString(get("$api/admin/stats", admin = true))

    suspend fun adminFeed(
        page: Int = 1,
        size: Int = 20,
        query: String? = null,
        type: FeedbackType? = null,
        status: FeedbackStatus? = null,
        publicState: PublicState? = null,
    ): FeedbackPage {
        val params = buildList {
            add("page=$page")
            add("size=$size")
            if (!query.isNullOrBlank()) add("q=${encodeQuery(query)}")
            type?.let { add("type=${it.api}") }
            status?.let { add("status=${it.api}") }
            publicState?.let { add("public_state=${it.api}") }
        }
        return json.decodeFromString(get("$api/admin/feedback?${params.joinToString("&")}", admin = true))
    }

    suspend fun adminDetail(no: String): FeedbackItem =
        json.decodeFromString(get("$api/admin/feedback/$no", admin = true))

    suspend fun adminReply(no: String, body: String, public: Boolean) {
        postJson(
            "$api/admin/feedback/$no/reply",
            """{"body":${quote(body)},"public":$public}""",
            admin = true,
        )
    }

    suspend fun adminStatus(no: String, status: FeedbackStatus, resolvedVersion: String? = null) {
        val version = resolvedVersion?.let { quote(it) } ?: "null"
        postJson(
            "$api/admin/feedback/$no/status",
            """{"status":"${status.api}","resolved_version":$version}""",
            admin = true,
        )
    }

    suspend fun adminPublic(no: String, action: String) {
        postJson("$api/admin/feedback/$no/public", """{"action":"$action"}""", admin = true)
    }

    suspend fun adminPin(no: String, pinned: Boolean) {
        postJson("$api/admin/feedback/$no/pin", """{"pinned":$pinned}""", admin = true)
    }

    suspend fun adminDelete(no: String) = deleteCall("$api/admin/feedback/$no", admin = true)

    /** 导出脱敏结构化数据，交给后续 AI 归并 Bug 用。 */
    suspend fun adminExport(sinceDays: Int = 30): String =
        get("$api/admin/export?since_days=$sinceDays", admin = true)

    suspend fun adminCreateAnnouncement(
        kind: String,
        title: String,
        body: String,
        version: String? = null,
        pinned: Boolean = false,
    ) {
        postJson(
            "$api/admin/announcements",
            """{"kind":"$kind","title":${quote(title)},"body":${quote(body)},""" +
                """"version":${version?.let { quote(it) } ?: "null"},"pinned":$pinned}""",
            admin = true,
        )
    }

    // ------------------------------------------------------------ 内部

    private fun feedQuery(
        scope: String,
        page: Int,
        size: Int,
        query: String?,
        type: FeedbackType?,
        status: FeedbackStatus?,
        sort: String,
    ): String {
        val params = buildList {
            add("scope=$scope")
            add("page=$page")
            add("size=$size")
            add("sort=$sort")
            if (!query.isNullOrBlank()) add("q=${encodeQuery(query)}")
            type?.let { add("type=${it.api}") }
            status?.let { add("status=${it.api}") }
        }
        return "?${params.joinToString("&")}"
    }

    private suspend fun get(url: String, auth: Boolean = false, admin: Boolean = false): String {
        val builder = Request.Builder().url(url).get()
        applyAuth(builder, auth, admin)
        return execute(builder.build())
    }

    private suspend fun postJson(url: String, payload: String, auth: Boolean = false, admin: Boolean = false): String {
        val builder = Request.Builder()
            .url(url)
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
        applyAuth(builder, auth, admin)
        return execute(builder.build())
    }

    private suspend fun deleteCall(url: String, auth: Boolean = false, admin: Boolean = false) {
        val builder = Request.Builder().url(url).delete()
        applyAuth(builder, auth, admin)
        execute(builder.build())
    }

    private fun applyAuth(builder: Request.Builder, auth: Boolean, admin: Boolean) {
        if (auth) credential()?.takeIf { it.isNotBlank() }?.let { builder.header("X-Feedback-Token", it) }
        // 管理接口一律逐请求带令牌；令牌为空时服务端会 401/403，不做本地放行
        if (admin) builder.header("Authorization", "Bearer " + adminToken())
    }

    /** 管理令牌与反馈凭证分开存：一个是管理员，一个是普通用户身份。 */
    var adminTokenProvider: () -> String? = { null }

    private fun adminToken(): String = adminTokenProvider().orEmpty()

    private suspend fun execute(request: Request): String = withContext(Dispatchers.IO) {
        try {
            http.newCall(request).execute().use { response ->
                val body = response.body.string()
                if (response.isSuccessful) return@withContext body
                throw errorFor(response.code, body)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: FeedbackException) {
            throw error
        } catch (error: IOException) {
            throw FeedbackException(
                FeedbackException.Kind.NETWORK,
                "网络连接失败，请检查网络后重试",
            )
        }
    }

    private fun errorFor(code: Int, body: String): FeedbackException {
        val detail = runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            (root["detail"] as? JsonObject)?.get("message")?.jsonPrimitive?.content
                ?: root["detail"]?.jsonPrimitive?.content
        }.getOrNull()
        val kind = when (code) {
            401 -> FeedbackException.Kind.UNAUTHORIZED
            403 -> FeedbackException.Kind.FORBIDDEN
            404 -> FeedbackException.Kind.NOT_FOUND
            413, 415, 422 -> FeedbackException.Kind.INVALID
            429 -> FeedbackException.Kind.RATE_LIMITED
            in 500..599 -> FeedbackException.Kind.SERVER
            else -> FeedbackException.Kind.INVALID
        }
        val fallback = when (kind) {
            FeedbackException.Kind.UNAUTHORIZED -> "身份凭证无效，请重新获取"
            FeedbackException.Kind.FORBIDDEN -> "没有权限执行该操作"
            FeedbackException.Kind.NOT_FOUND -> "内容不存在或已删除"
            FeedbackException.Kind.RATE_LIMITED -> "操作太频繁，请稍后再试"
            FeedbackException.Kind.SERVER -> "服务器暂时不可用（$code）"
            else -> "请求未通过校验（$code）"
        }
        return FeedbackException(kind, detail?.takeIf { it.isNotBlank() } ?: fallback, code)
    }

    private fun encodeQuery(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8")

    private fun quote(value: String): String = Json.encodeToString(String.serializer(), value)

    companion object {
        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
}
