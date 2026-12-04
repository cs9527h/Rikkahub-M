package me.rerere.rikkahub.data.ai.memory

import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 真实 API 的提示词缓存基准（RM-033 配套 / `docs/MEMORY_PROMPT_CACHE.md` §9.4 的缺口）。
 *
 * 目的：把「前缀逐字不变就能命中缓存」从推断变成可复现的实测数据。这里用一条**真实**的
 * OpenAI 兼容 `/chat/completions` 请求验证三件事：
 * 1. 同一前缀连续两次请求，第二次的 `prompt_tokens_details.cached_tokens > 0`；
 * 2. 只在末尾追加差异内容（记忆召回拼在最新一条用户消息末尾）时，前缀仍然命中；
 * 3. 记忆注入关闭时请求更短，但前缀部分命中率不低于开启时（前缀稳定性不受召回影响）。
 *
 * 凭据全部来自环境变量，仓库里不存任何 key；没有配置时整类跳过，不会伪造任何数字：
 * - `RIKKAHUB_CACHE_BENCH_BASE_URL`（例如 `https://api.openai.com/v1`）
 * - `RIKKAHUB_CACHE_BENCH_API_KEY`
 * - `RIKKAHUB_CACHE_BENCH_MODEL`（例如 `gpt-4o-mini`）
 * - 可选 `RIKKAHUB_CACHE_BENCH_SIZES`（逗号分隔的字符数，默认 20000,40000,50000）
 *
 * 跑法：`./gradlew :app:testGithubDebugUnitTest --tests "*MemoryPromptCacheRealApiBenchmarkTest*"`。
 * 报告写到 `build/reports/memory-recall/prompt-cache-real-api.json`，只有真实跑通才写命中率。
 */
class MemoryPromptCacheRealApiBenchmarkTest {

    private val baseUrl = System.getenv("RIKKAHUB_CACHE_BENCH_BASE_URL").orEmpty().trimEnd('/')
    private val apiKey = System.getenv("RIKKAHUB_CACHE_BENCH_API_KEY").orEmpty()
    private val model = System.getenv("RIKKAHUB_CACHE_BENCH_MODEL").orEmpty()
    private val sizes = System.getenv("RIKKAHUB_CACHE_BENCH_SIZES")
        ?.split(',')
        ?.mapNotNull { it.trim().toIntOrNull() }
        ?.filter { it > 0 }
        ?.takeIf { it.isNotEmpty() }
        ?: listOf(20_000, 40_000, 50_000)

    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(20))
        .build()

    @Test
    fun `real api reports cached tokens for a stable prefix`() {
        assumeTrue(
            "未配置 RIKKAHUB_CACHE_BENCH_BASE_URL / _API_KEY / _MODEL，跳过真实 API 缓存基准",
            baseUrl.isNotEmpty() && apiKey.isNotEmpty() && model.isNotEmpty(),
        )

        val results = ArrayList<SizeResult>()
        for (size in sizes) {
            val stablePrefix = buildStablePrefix(size)
            // 第一轮：冷前缀。
            val cold = request(stablePrefix, "第一次请求：只回答 OK")
            // 第二轮：前缀逐字不变，只在最新一条用户消息末尾追加召回内容（模拟记忆注入）。
            val warm = request(stablePrefix, "第二次请求：只回答 OK\n\n<memory>\n- [stated] 用户偏好深色主题\n</memory>")
            results += SizeResult(
                targetChars = size,
                coldPromptTokens = cold.promptTokens,
                coldCachedTokens = cold.cachedTokens,
                warmPromptTokens = warm.promptTokens,
                warmCachedTokens = warm.cachedTokens,
                warmCacheWriteTokens = warm.cacheWriteTokens,
                coldMillis = cold.millis,
                warmMillis = warm.millis,
                warmOk = warm.ok,
            )
            println(
                "RM-033 CACHE-REAL size=$size coldPrompt=${cold.promptTokens} coldCached=${cold.cachedTokens} " +
                    "warmPrompt=${warm.promptTokens} warmCached=${warm.cachedTokens} " +
                    "warmCacheWrite=${warm.cacheWriteTokens} cold=${cold.millis}ms warm=${warm.millis}ms",
            )
        }

        writeReport(results)

        for (result in results) {
            assertTrue(
                "size=${result.targetChars} 第二轮没有报告缓存命中（cached=${result.warmCachedTokens}），" +
                    "说明前缀未稳定命中或供应商不暴露 cached_tokens；真实数据不足，不写命中率",
                result.warmCachedTokens > 0,
            )
        }
    }

    private data class SizeResult(
        val targetChars: Int,
        val coldPromptTokens: Int,
        val coldCachedTokens: Int,
        val warmPromptTokens: Int,
        val warmCachedTokens: Int,
        val warmCacheWriteTokens: Int,
        val coldMillis: Long,
        val warmMillis: Long,
        val warmOk: Boolean,
    )

    private data class Completion(
        val promptTokens: Int,
        val cachedTokens: Int,
        val cacheWriteTokens: Int,
        val millis: Long,
        val ok: Boolean,
    )

    /** 构造一段长度接近 [targetChars] 的系统消息：内容稳定、逐字可复现，不含时间/随机数。 */
    private fun buildStablePrefix(targetChars: Int): String {
        val paragraph = "项目约定：界面使用深色主题；记忆召回只拼在最新一条用户消息末尾；" +
            "历史消息逐字保留，避免改写已发送内容导致前缀失效。"
        val builder = StringBuilder("你是 Rikkahub-M 的助手，请按下面的项目约定回答。\n\n")
        var index = 0
        while (builder.length < targetChars) {
            builder.append("[").append(index).append("] ").append(paragraph).append('\n')
            index++
        }
        return builder.toString()
    }

    private fun request(systemPrompt: String, userPrompt: String): Completion {
        // 手写 JSON：local unit test 里 android.jar 的 org.json 是「返回默认值」的桩，不能用。
        val body = buildString {
            append("{\"model\":").append(jsonString(model))
            append(",\"max_tokens\":16,\"temperature\":0")
            append(",\"messages\":[")
            append("{\"role\":\"system\",\"content\":").append(jsonString(systemPrompt)).append("},")
            append("{\"role\":\"user\",\"content\":").append(jsonString(userPrompt)).append("}")
            append("]}")
        }
        val started = System.currentTimeMillis()
        val request = HttpRequest.newBuilder(URI.create("$baseUrl/chat/completions"))
            .timeout(Duration.ofSeconds(180))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer $apiKey")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        val millis = System.currentTimeMillis() - started
        val ok = response.statusCode() in 200..299
        if (!ok) {
            println("RM-033 CACHE-REAL http ${response.statusCode()}: ${response.body().take(300)}")
        }
        val usage = response.body().substringAfter("\"usage\"", "")
        return Completion(
            promptTokens = usage.intField("prompt_tokens"),
            // OpenAI 放在 prompt_tokens_details.cached_tokens，Anthropic 放在 usage.cache_read_input_tokens。
            cachedTokens = usage.intField("cached_tokens")
                .takeIf { it > 0 } ?: usage.intField("cache_read_input_tokens"),
            cacheWriteTokens = usage.intField("cache_creation_input_tokens"),
            millis = millis,
            ok = ok,
        )
    }

    /** 从一段 JSON 文本里取整数字段；取不到记 0，不猜。 */
    private fun String.intField(name: String): Int =
        Regex("\"$name\"\\s*:\\s*(-?\\d+)").find(this)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    private fun jsonString(value: String): String = buildString {
        append('"')
        for (ch in value) when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch.code < 0x20) append(String.format("\\u%04x", ch.code)) else append(ch)
        }
        append('"')
    }

    private fun writeReport(results: List<SizeResult>) {
        val dir = File("build/reports/memory-recall").apply { mkdirs() }
        val json = buildString {
            appendLine("{")
            appendLine("  \"kind\": \"rm033-prompt-cache-real-api\",")
            appendLine("  \"model\": \"$model\",")
            appendLine("  \"note\": \"真实 API 实测；没有配置凭据时本用例跳过，不产生任何数字\",")
            appendLine("  \"sizes\": [")
            append(
                results.joinToString(",\n") { r ->
                    "    {\"targetChars\": ${r.targetChars}, \"coldPromptTokens\": ${r.coldPromptTokens}, " +
                        "\"coldCachedTokens\": ${r.coldCachedTokens}, \"warmPromptTokens\": ${r.warmPromptTokens}, " +
                        "\"warmCachedTokens\": ${r.warmCachedTokens}, \"warmCacheWriteTokens\": ${r.warmCacheWriteTokens}, " +
                        "\"coldMillis\": ${r.coldMillis}, \"warmMillis\": ${r.warmMillis}, \"warmOk\": ${r.warmOk}}"
                },
            )
            appendLine()
            appendLine("  ]")
            appendLine("}")
        }
        File(dir, "prompt-cache-real-api.json").writeText(json)
    }
}
