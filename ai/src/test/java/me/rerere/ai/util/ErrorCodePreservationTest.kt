package me.rerere.ai.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 404 有两种完全不同的含义：模型不存在、端点写错。OpenAI 用 `code` 区分，
 * 而 decode 一旦只保留 message，客户端就只能把它们一起报成"端点错误"。
 */
class ErrorCodePreservationTest {
    private fun decode(raw: String) =
        Json.parseToJsonElement(raw).jsonObject.parseErrorDetail()

    @Test fun keepsModelNotFoundCode() {
        val error = decode("""{"error":{"code":"model_not_found","message":"model not exist"}}""")
        assertEquals("model_not_found", error.errorCode)
        assertEquals("用户文案里不能出现技术码", "model not exist", error.message)
    }

    @Test fun keepsCodeOfTopLevelEnvelope() {
        val error = decode("""{"code":"invalid_api_key","message":"bad key"}""")
        assertEquals("invalid_api_key", error.errorCode)
    }

    @Test fun plainMessageIsUnchanged() {
        val error = decode("""{"error":{"message":"boom"}}""")
        assertEquals("boom", error.message)
        assertNull(error.errorCode)
    }
}
