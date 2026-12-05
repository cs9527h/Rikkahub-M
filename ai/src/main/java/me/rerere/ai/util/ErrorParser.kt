package me.rerere.ai.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Duration

/**
 * 服务端返回的结构化错误。
 *
 * [statusCode] / [retryAfter] 是给重试策略看的：429 要按 `Retry-After` 等，401/403 不该重试。
 * 解析错误体本身拿不到这两个值，所以都由调用点（[streamFailure] 等）带进来，默认 null 表示未知。
 */
class HttpException(
    message: String,
    val statusCode: Int? = null,
    val retryAfter: Duration? = null,
    /** false 表示"再试也没用"（额度为 0、账号没开通），重试策略必须直接放弃 */
    val retryable: Boolean = true,
    /**
     * 服务端给出的分类码（OpenAI `code`、Google `status`、Anthropic `type`）。
     *
     * 结构化错误体里分类码与人类可读消息是分开的两个字段，而消息文本要直接给用户看、
     * 不能掺进机器码；分类（例如"模型不存在"与"协议不对"）只能靠这个字段。
     */
    val providerCode: String? = null,
) : RuntimeException(message)

/**
 * 某些账号（例如只有订阅、没有 API 计费额度）在 429 里返回 `Requests per Minute (actual/limit): 0/0`。
 * 这既不是网络故障也不是“稍后重试就好”，客户端必须明确说出来，避免用户反复重试或误以为要充值。
 */
private val ZERO_RATE_LIMIT = Regex("""Requests per Minute[^\n]*: *\d+ */ *0(?!\d)""")

/** 额度为 0 属于账号配置问题，包装成不可重试的错误，避免白等三次退避 */
fun rateLimitEntitlementException(code: Int, body: String?): HttpException? =
    rateLimitEntitlementMessage(code, body)?.let { HttpException(it, retryable = false) }

fun rateLimitEntitlementMessage(code: Int, body: String?): String? {
    if (code != 429 || body.isNullOrBlank()) return null
    if (!ZERO_RATE_LIMIT.containsMatchIn(body)) return null
    return "该账号在此接口的请求额度为 0（RPM 0/0）：登录凭据没有这个通道的调用权限。" +
        "请改用对应的 API Key 计费方式，或等待服务方开放该订阅通道；重复重试不会恢复。"
}

/**
 * 错误体里的分类码：OpenAI 用 `code`、Google 用 `status`、Anthropic 用 `type`。
 * 只在值是标量时取，避免把嵌套对象拼进消息。
 */
internal fun JsonObject.providerCodeOrNull(): String? =
    PROVIDER_CODE_KEYS.firstNotNullOfOrNull { key ->
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("error", ignoreCase = true) }
    }

private val PROVIDER_CODE_KEYS = listOf("code", "type", "status")

fun JsonElement.parseErrorDetail(): HttpException {
    return when (this) {
        is JsonObject -> {
            // 尝试获取常见的错误字段
            val errorFields = listOf("error", "detail", "message", "description")

            // 查找第一个存在的错误字段
            val foundField = errorFields.firstOrNull { this[it] != null }

            if (foundField != null) {
                // 递归解析找到的字段值
                val detail = this[foundField]!!.parseErrorDetail()
                // 分类码与消息常是并列的两个字段（{"error":{"code":"model_not_found",
                // "message":"..."}}）。消息要保持原样给用户看，分类码单独带出去，否则
                // 「模型不存在」会被上层归类成「协议不对」。
                val code = providerCodeOrNull()
                    ?: (this[foundField] as? JsonObject)?.providerCodeOrNull()
                if (code != null && detail.providerCode == null) {
                    HttpException(
                        detail.message ?: code,
                        detail.statusCode,
                        detail.retryAfter,
                        detail.retryable,
                        code,
                    )
                } else {
                    detail
                }
            } else {
                // 如果没有找到任何错误字段，序列化整个对象
                HttpException(Json.encodeToString(JsonElement.serializer(), this))
            }
        }

        is JsonArray -> {
            if (this.isEmpty()) {
                HttpException("Unknown error: Empty JSON array")
            } else {
                // 递归解析数组的第一个元素
                this.first().parseErrorDetail()
            }
        }

        is JsonPrimitive -> {
            // 对于基本类型，直接使用其内容
            HttpException(this.jsonPrimitive.content)
        }

        else -> {
            // 其他情况，序列化整个元素
            HttpException(Json.encodeToString(JsonElement.serializer(), this))
        }
    }
}
