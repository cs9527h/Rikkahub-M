package me.rerere.rikkahub.data.ai.memory

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * RM-038：真正的远端 Embedding 生产路径（OpenAI 兼容 `POST /embeddings`）。
 *
 * 行为约定：
 * - 同步 [embed] 永远返回 null：召回路径上不允许同步联网，远端向量只从缓存命中；
 * - [embedDocuments]/[embedQuery] 是 suspend，调用方给超时；超时、HTTP 错误、响应缺项、
 *   维度不一致都返回 null，调用方逐条回退到关键词召回；
 * - 一次请求批量编码，减少往返；返回顺序与输入严格对应（按 `index` 归位）。
 *
 * 这里不记录、不打印任何文本内容或响应体，异常只留在调用方的脱敏日志里。
 */
class RemoteEmbeddingProvider(
    private val client: OkHttpClient,
    private val url: String,
    private val apiKey: String,
    private val model: String,
    private val extraHeaders: List<Pair<String, String>> = emptyList(),
    /** 已知维度；0 表示以服务端返回为准（不同模型的维度不同，不猜测）。 */
    override val dimension: Int = 0,
    override val minCosine: Float = MemoryVectorIndex.MIN_COSINE,
    private val timeoutMs: Long = 2_000,
) : EmbeddingProvider {

    override fun embed(text: String): FloatArray? = null

    override suspend fun embedQuery(text: String): FloatArray? = request(listOf(text)).firstOrNull()

    override suspend fun embedDocuments(texts: List<String>): List<FloatArray?> {
        if (texts.isEmpty()) return emptyList()
        return request(texts)
    }

    /** 单次批量请求；失败整体返回同样长度的 null 列表，调用方据此只用关键词。 */
    private suspend fun request(texts: List<String>): List<FloatArray?> = withContext(Dispatchers.IO) {
        val body = buildRequestJson(texts)
        val result = withTimeoutOrNull(timeoutMs) {
            runCatching { execute(body, texts.size) }.getOrNull()
        }
        if (result == null) List(texts.size) { null } else result
    }

    private fun buildRequestJson(texts: List<String>): String {
        val array = JsonArray(texts.map { JsonPrimitive(it) })
        return JsonObject(
            mapOf(
                "model" to JsonPrimitive(model),
                "input" to array,
            )
        ).toString()
    }

    private fun execute(body: String, expectedCount: Int): List<FloatArray?>? {
        val builder = Request.Builder()
            .url(url)
            .post(body.toRequestBody(JSON))
            .header("Authorization", "Bearer $apiKey")
        for ((name, value) in extraHeaders) {
            if (name.isNotBlank() && value.isNotBlank()) builder.header(name, value)
        }
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) return null
            val text = response.body.string()
            return parseEmbeddingResponse(text, expectedCount)
        }
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()

        /** 共享客户端的最小构造：只改超时，不额外起线程池。 */
        fun client(base: OkHttpClient, timeoutMs: Long): OkHttpClient = base.newBuilder()
            .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()

        /**
         * 解析 `{"data":[{"embedding":[...],"index":0}, ...]}`。
         *
         * 容忍字段顺序与多余字段；缺 `data`、`embedding` 不是数字数组、出现 NaN/Infinity 时，
         * 对应位置返回 null（而不是 0 向量——0 向量与任何文本都无关，会被当成「有效但无关」）。
         */
        fun parseEmbeddingResponse(body: String, expectedCount: Int = -1): List<FloatArray?>? {
            val root = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
            val data = root["data"] as? JsonArray ?: return null
            if (data.isEmpty()) return null
            // 长度必须与输入条数一致：调用方按位置把向量配给记忆。服务端少回、漏回一条时，
            // 绝不能压缩列表长度，否则后面的向量会错位贴到别的记忆上（召回串味且无从发现）。
            val ordered = arrayOfNulls<FloatArray>(if (expectedCount >= 0) expectedCount else data.size)
            // OpenAI responses carry explicit indices. Only a complete, wholly unindexed
            // compatibility response can be mapped positionally without guessing a missing row.
            val positional = expectedCount >= 0 && data.size == expectedCount &&
                data.all { it is JsonObject && "index" !in it }
            val seen = BooleanArray(ordered.size)
            data.forEachIndexed { fallbackIndex, element ->
                val item = element as? JsonObject ?: return@forEachIndexed
                val index = if (positional) fallbackIndex else {
                    (item["index"] as? JsonPrimitive)?.content?.toIntOrNull() ?: return@forEachIndexed
                }
                if (index !in ordered.indices) return@forEachIndexed
                if (seen[index]) {
                    // A duplicate makes the slot ambiguous, including when one vector is malformed.
                    ordered[index] = null
                    return@forEachIndexed
                }
                seen[index] = true
                val vector = (item["embedding"] as? JsonArray)?.let { values ->
                    val parsed = ArrayList<Float>(values.size)
                    for (value in values) {
                        val number = (value as? JsonPrimitive)?.content?.toFloatOrNull() ?: return@let null
                        parsed += number
                    }
                    if (parsed.isEmpty()) null else parsed.toFloatArray()
                }
                if (vector != null && vector.isNotEmpty() && vector.none { it.isNaN() || it.isInfinite() }) {
                    ordered[index] = vector
                }
            }
            return if (ordered.all { it == null }) null else ordered.toList()
        }
    }
}
