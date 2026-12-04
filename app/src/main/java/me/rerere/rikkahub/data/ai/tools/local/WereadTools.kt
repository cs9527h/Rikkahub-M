package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * 微信读书官方 Agent API（POST /api/agent/gateway）。
 *
 * 只用 Kotlin + OkHttp，不依赖 MCP 服务器、Node 或 Linux。
 * 凭据是用户自己填的 WEREAD_API_KEY；没有就不发请求，返回可操作的提示。
 */
private const val WEREAD_GATEWAY = "https://i.weread.qq.com/api/agent/gateway"
private const val WEREAD_SKILL_VERSION = "1.0.6"
private const val WEREAD_MAX_CHARS = 12_000

private val wereadHttp by lazy {
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        // 整次调用的硬上限：网关卡住时不要让一次工具调用无限期挂着
        .callTimeout(60, TimeUnit.SECONDS)
        .build()
}

/**
 * 微信读书接口的固定错误分类。
 *
 * 只用枚举 wire 值，不回传异常原文：OkHttp 的异常 message 里可能带请求地址，
 * 而 Authorization 头里的 Key 绝不能出现在任何返回体或日志里。
 */
internal enum class WereadError(val wire: String) {
    NO_KEY("no_api_key"),
    UNAUTHORIZED("unauthorized"),
    RATE_LIMITED("rate_limited"),
    BAD_REQUEST("bad_request"),
    SERVER("server"),
    BAD_RESPONSE("bad_response"),
    TIMEOUT("timeout"),
    NETWORK("network"),
}

/** HTTP 状态码 → 固定错误码：401/403 是 Key 失效，429 是限流，5xx 是网关自身问题。 */
internal fun classifyWereadStatus(code: Int): WereadError = when {
    code == 401 || code == 403 -> WereadError.UNAUTHORIZED
    code == 429 -> WereadError.RATE_LIMITED
    code in 400..499 -> WereadError.BAD_REQUEST
    code in 500..599 -> WereadError.SERVER
    else -> WereadError.BAD_RESPONSE
}

/** 异常类型 → 固定错误码：超时单独一类，其余连接问题归 network。 */
internal fun classifyWereadFailure(error: Throwable): WereadError {
    var cursor: Throwable? = error
    var depth = 0
    while (cursor != null && depth < 4) {
        when (cursor) {
            is SocketTimeoutException, is InterruptedIOException -> return WereadError.TIMEOUT
        }
        cursor = cursor.cause
        depth++
    }
    return WereadError.NETWORK
}

/** 统一错误回包：只有固定码 + 一句可操作的说明，绝不含 Key、地址或异常原文。 */
internal fun wereadErrorJson(error: WereadError, message: String): String =
    """{"error":"${error.wire}","message":"$message"}"""

/** 401/403 时给用户的动作提示：去设置里换 Key，而不是让模型反复重试。 */
internal const val WEREAD_UNAUTHORIZED_MESSAGE =
    "微信读书授权失败（Key 无效或已过期）：请到「设置 → 扩展 → 预制 → 微信读书」重新填入 WEREAD_API_KEY。"

private val wereadJsonMedia = "application/json; charset=utf-8".toMediaType()

internal suspend fun callWeread(
    apiKey: String,
    apiName: String,
    params: Map<String, JsonPrimitive>,
): String {
    if (apiKey.isBlank()) {
        return wereadErrorJson(
            WereadError.NO_KEY,
            "微信读书未授权：请在「设置 → 扩展 → 预制 → 微信读书」填入 WEREAD_API_KEY（wrk- 开头），保存后再试。",
        )
    }
    return withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("api_name", apiName)
            put("skill_version", WEREAD_SKILL_VERSION)
            params.forEach { (k, v) -> put(k, v) }
        }
        val request = Request.Builder()
            .url(WEREAD_GATEWAY)
            .header("Authorization", "Bearer $apiKey")
            .post(body.toString().toRequestBody(wereadJsonMedia))
            .build()
        runCatching {
            wereadHttp.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val error = classifyWereadStatus(response.code)
                    wereadErrorJson(
                        error,
                        when (error) {
                            WereadError.UNAUTHORIZED -> WEREAD_UNAUTHORIZED_MESSAGE
                            WereadError.RATE_LIMITED -> "微信读书接口限流（429），请稍后再试。"
                            WereadError.SERVER -> "微信读书服务端异常（${response.code}），请稍后再试。"
                            else -> "微信读书接口拒绝了这次请求（${response.code}）。"
                        },
                    )
                } else {
                    // 控制返回体长度：官方回包可能很长，截断避免吃掉上下文
                    if (text.length > WEREAD_MAX_CHARS) {
                        text.take(WEREAD_MAX_CHARS) + "\n…[响应已截断，共 ${text.length} 字符]"
                    } else text
                }
            }
        }.getOrElse { e ->
            // 异常原文不进返回体（可能带请求地址）：只留固定分类与一句提示
            val error = classifyWereadFailure(e)
            wereadErrorJson(
                error,
                if (error == WereadError.TIMEOUT) {
                    "请求微信读书超时，请检查网络后重试。"
                } else {
                    "请求微信读书失败（网络不可达或连接被中断）。"
                },
            )
        }
    }
}

/**
 * 装配微信读书工具。
 *
 * 未授权（没有填 WEREAD_API_KEY）时返回**空列表**，而不是装配一组「一调就报没授权」的工具：
 * 未授权的工具定义不该进入模型上下文，白占 system 前缀的 token，还会让模型反复试调。
 * 用户填好 Key 后，下一次组装工具时它们才会出现。
 */
internal fun buildWereadTools(keyProvider: () -> String): List<Tool> {
    if (keyProvider().isBlank()) return emptyList()
    fun key(): String = keyProvider()

    val shelf = Tool(
        name = "weread_shelf",
        description = "微信读书书架。返回 books[]（电子书）与 albums[]（有声书/专辑），两者要分开统计。",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("limit", buildJsonObject {
                        put("type", "integer")
                        put("description", "最多展示多少条，默认 30")
                    })
                },
            )
        },
        execute = {
            val max = (it.jsonObject["limit"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 30
            listOf(UIMessagePart.Text(trimWereadShelf(callWeread(key(), "/shelf/sync", emptyMap()), max)))
        },
    )

    val progress = Tool(
        name = "weread_progress",
        description = "某本书的阅读进度与累计阅读时长。bookId 可从 weread_shelf 或 weread_search 获取。",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("bookId", buildJsonObject {
                        put("type", "string")
                        put("description", "书籍 ID")
                    })
                },
                required = listOf("bookId"),
            )
        },
        execute = {
            val bookId = (it.jsonObject["bookId"] as? JsonPrimitive)?.content.orEmpty()
            listOf(UIMessagePart.Text(callWeread(key(), "/book/getprogress", mapOf("bookId" to JsonPrimitive(bookId)))))
        },
    )

    val notes = Tool(
        name = "weread_notes",
        description = "某本书的个人划线内容（含章节），可附带个人想法/点评。",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("bookId", buildJsonObject { put("type", "string"); put("description", "书籍 ID") })
                    put("limit", buildJsonObject { put("type", "integer"); put("description", "最多条数，默认 50") })
                    put("includeThoughts", buildJsonObject { put("type", "boolean"); put("description", "是否同时取个人想法/点评，默认 false") })
                },
                required = listOf("bookId"),
            )
        },
        execute = {
            val obj = it.jsonObject
            val bookId = (obj["bookId"] as? JsonPrimitive)?.content.orEmpty()
            val includeThoughts = (obj["includeThoughts"] as? JsonPrimitive)?.content?.toBoolean() ?: false
            val highlights = callWeread(key(), "/book/bookmarklist", mapOf("bookId" to JsonPrimitive(bookId)))
            if (!includeThoughts) {
                listOf(UIMessagePart.Text(highlights))
            } else {
                val thoughts = callWeread(
                    key(),
                    "/review/list/mine",
                    mapOf("bookId" to JsonPrimitive(bookId), "count" to JsonPrimitive(50), "synckey" to JsonPrimitive(0)),
                )
                listOf(UIMessagePart.Text("""{"highlights":$highlights,"thoughts":$thoughts}"""))
            }
        },
    )

    val stats = Tool(
        name = "weread_stats",
        description = "阅读统计：本周/本月/本年/总计的阅读时长（秒）、阅读天数、读完本数、偏好分类。",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("period", buildJsonObject {
                        put("type", "string")
                        put("enum", kotlinx.serialization.json.buildJsonArray {
                            add(JsonPrimitive("week")); add(JsonPrimitive("month")); add(JsonPrimitive("year")); add(JsonPrimitive("all"))
                        })
                        put("description", "week/month/year/all，默认 month")
                    })
                },
            )
        },
        execute = {
            val period = (it.jsonObject["period"] as? JsonPrimitive)?.content ?: "month"
            val mode = when (period) {
                "week" -> "weekly"
                "year" -> "annually"
                "all" -> "overall"
                else -> "monthly"
            }
            listOf(UIMessagePart.Text(callWeread(key(), "/readdata/detail", mapOf("mode" to JsonPrimitive(mode)))))
        },
    )

    val search = Tool(
        name = "weread_search",
        description = "微信读书书城搜索。scope: 0=全部 10=电子书 14=有声书 6=作者 13=书单。",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("keyword", buildJsonObject { put("type", "string"); put("description", "检索词") })
                    put("scope", buildJsonObject { put("type", "integer"); put("description", "默认 10（电子书）") })
                    put("count", buildJsonObject { put("type", "integer"); put("description", "默认 10") })
                },
                required = listOf("keyword"),
            )
        },
        execute = {
            val obj = it.jsonObject
            val keyword = (obj["keyword"] as? JsonPrimitive)?.content.orEmpty()
            val scope = (obj["scope"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 10
            val count = (obj["count"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 10
            listOf(
                UIMessagePart.Text(
                    callWeread(
                        key(),
                        "/store/search",
                        mapOf(
                            "keyword" to JsonPrimitive(keyword),
                            "scope" to JsonPrimitive(scope),
                            "count" to JsonPrimitive(count),
                            "context" to JsonPrimitive("用户在 RikkaHub 中搜索书籍：$keyword"),
                        ),
                    ),
                ),
            )
        },
    )

    return listOf(shelf, progress, notes, stats, search)
}

/** 书架回包裁剪：只保留书名/作者/进度字段，避免整包 JSON 吃上下文。 */
private fun trimWereadShelf(raw: String, limit: Int): String {
    if (!raw.trimStart().startsWith("{")) return raw
    return runCatching {
        val root = kotlinx.serialization.json.Json.Default.parseToJsonElement(raw).jsonObject
        val books = (root["books"] as? kotlinx.serialization.json.JsonArray).orEmpty()
        val albums = (root["albums"] as? kotlinx.serialization.json.JsonArray).orEmpty()
        buildJsonObject {
            put("ebookCount", books.size)
            put("albumCount", albums.size)
            put("mp", root["mp"] != null && root["mp"].toString() != "null")
            put("books", kotlinx.serialization.json.buildJsonArray {
                books.take(limit).forEach { b ->
                    val o = b.jsonObject
                    add(buildJsonObject {
                        put("bookId", o["bookId"]?.toString()?.trim('"').orEmpty())
                        put("title", o["title"]?.toString()?.trim('"').orEmpty())
                        put("author", o["author"]?.toString()?.trim('"').orEmpty())
                        put("category", o["category"]?.toString()?.trim('"').orEmpty())
                        put("finishReading", o["finishReading"]?.toString().orEmpty())
                        put("readUpdateTime", o["readUpdateTime"]?.toString().orEmpty())
                    })
                }
            })
            put("albums", kotlinx.serialization.json.buildJsonArray {
                albums.take(limit).forEach { a ->
                    val info = a.jsonObject["albumInfo"]?.jsonObject ?: return@forEach
                    add(buildJsonObject {
                        put("albumId", info["albumId"]?.toString()?.trim('"').orEmpty())
                        put("name", info["name"]?.toString()?.trim('"').orEmpty())
                        put("authorName", info["authorName"]?.toString()?.trim('"').orEmpty())
                        put("trackCount", info["trackCount"]?.toString().orEmpty())
                        put("finish", info["finish"]?.toString().orEmpty())
                    })
                }
            })
        }.toString()
    }.getOrDefault(raw.take(WEREAD_MAX_CHARS))
}
