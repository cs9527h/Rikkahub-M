package me.rerere.ai.util

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 结构化错误体的「消息」与「分类码」是并列字段，消息要原样给用户看，分类码必须单独带出去。
 *
 * 背景：[streamFailure] 把 4xx/5xx 交给 [parseErrorDetail] 之后，`{"error":{"code":"model_not_found",
 * "message":"..."}}` 只留下了 message，`code` 整个丢掉；上层 `classifyConnectionFailure` 只能靠
 * 消息文本猜分类，404 + 模型不存在被归成「协议不对」，诊断里也看不到分类码。
 */
class ProviderErrorCodeTest {

    @Test
    fun `provider code is kept next to an unchanged message`() {
        val detail = json.parseToJsonElement(
            """{"error":{"code":"model_not_found","message":"Model gpt-synthetic does not exist"}}"""
        ).parseErrorDetail()

        // 消息文本原样保留：它是直接展示给用户的，不能掺进机器码
        assertEquals("Model gpt-synthetic does not exist", detail.message)
        assertEquals("model_not_found", detail.providerCode)
        assertNull(detail.statusCode)
    }

    @Test
    fun `google status and anthropic type are recognised as provider codes`() {
        val google = json.parseToJsonElement(
            """{"error":{"status":"RESOURCE_EXHAUSTED","message":"Quota exceeded"}}"""
        ).parseErrorDetail()
        assertEquals("Quota exceeded", google.message)
        assertEquals("RESOURCE_EXHAUSTED", google.providerCode)

        val anthropic = json.parseToJsonElement(
            """{"type":"error","error":{"type":"invalid_request_error","message":"bad model"}}"""
        ).parseErrorDetail()
        assertEquals("bad model", anthropic.message)
        assertEquals("invalid_request_error", anthropic.providerCode)
    }

    @Test
    fun `http status hint keeps the provider code`() {
        response(
            404,
            """{"error":{"code":"model_not_found","message":"Model gpt-synthetic does not exist"}}""",
        ).use { http ->
            val failure = streamFailure("openai-chat.generateText", null, http)

            assertEquals("Model gpt-synthetic does not exist", failure.message)
            assertEquals(404, failure.httpStatus())
            val detail = failure as HttpException
            assertEquals("model_not_found", detail.providerCode)
        }
    }

    @Test
    fun `plain text error pages carry no provider code`() {
        response(404, "endpoint not found").use { http ->
            val failure = streamFailure("openai-chat.generateText", null, http)
            assertEquals(404, failure.httpStatus())
            assertNull((failure as? HttpException)?.providerCode)
            assertTrue(failure.message.orEmpty().contains("404"))
        }
    }

    @Test
    fun `nested objects are never flattened into a provider code`() {
        val detail = json.parseToJsonElement(
            """{"error":{"code":{"nested":"gone"},"message":"opaque"}}"""
        ).parseErrorDetail()
        assertEquals("opaque", detail.message)
        assertNull(detail.providerCode)
    }

    private fun response(code: Int, text: String): Response = Response.Builder()
        .request(Request.Builder().url("https://example.test/v1/chat/completions").build())
        .protocol(Protocol.HTTP_1_1).code(code).message("error").body(text.toResponseBody()).build()
}
