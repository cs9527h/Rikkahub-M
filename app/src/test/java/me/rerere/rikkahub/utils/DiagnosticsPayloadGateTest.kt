package me.rerere.rikkahub.utils

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 客户端发送前的空批次闸门：服务端 `metrics` min_length=1，空数组必 400。
 */
class DiagnosticsPayloadGateTest {

    @Test
    fun `empty or missing metrics is not uploadable`() {
        assertFalse(hasUploadableMetrics(JSONObject().put("metrics", JSONArray())))
        assertFalse(hasUploadableMetrics(JSONObject()))
    }

    @Test
    fun `one metric is uploadable`() {
        val payload = JSONObject().put(
            "metrics",
            JSONArray().put(JSONObject().put("id", "crash_count").put("count", 1)),
        )
        assertTrue(hasUploadableMetrics(payload))
    }
}
