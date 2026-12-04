package me.rerere.rikkahub.data.feedback

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * 反馈客户端的契约测试：URL、请求头、请求体、错误映射全走真实代码，只有网络层是假的。
 * 这些用例保证「失败不会被当成成功」，以及私密凭证不会漏到公开请求里。
 */
class FeedbackClientTest {
    private class RecordingTransport(
        private var reply: FeedbackReply,
        private val throwOnCall: Boolean = false,
    ) : FeedbackTransport {
        val calls = mutableListOf<Triple<String, String, Map<String, String>>>()
        var lastBody: String? = null

        override suspend fun execute(
            method: String,
            url: String,
            body: String?,
            headers: Map<String, String>,
        ): FeedbackReply {
            calls += Triple(method, url, headers)
            lastBody = body
            if (throwOnCall) throw IOException("offline")
            return reply
        }
    }

    private fun client(transport: FeedbackTransport) =
        FeedbackClient(transport = transport, baseUrl = "https://example.test/telemetry/")

    @Test
    fun `submit posts to feedback endpoint with private visibility by default`() = runBlocking {
        val transport = RecordingTransport(
            FeedbackReply(
                201,
                """{"public_id":"FB-AAAAA-BBBBB","query_token":"tok","status":"open","retention_days":180}""",
            ),
        )
        val result = client(transport).submit(
            draft = FeedbackDraft(category = "bug", body = "  导出卡住  "),
            appVersion = "2.1.0",
            sdkMajor = 34,
            locale = "zh-CN",
        )

        assertTrue(result is FeedbackResult.Ok)
        val created = (result as FeedbackResult.Ok).value
        assertEquals("FB-AAAAA-BBBBB", created.publicId)
        assertEquals("https://example.test/telemetry/v1/feedback", transport.calls.single().second)
        assertEquals("POST", transport.calls.single().first)
        val body = transport.lastBody.orEmpty()
        assertTrue(body.contains("\"visibility\":\"private\""))
        assertTrue(body.contains("\"body\":\"导出卡住\""))
        assertTrue("联系方式为空时不应该出现在请求体里", !body.contains("\"contact\""))
    }

    @Test
    fun `owner query sends the private token header`() = runBlocking {
        val transport = RecordingTransport(
            FeedbackReply(
                200,
                """{"public_id":"FB-AAAAA-BBBBB","category":"bug","status":"open","body":"x","created_at":"2026-12-04T00:00:00Z"}"""
            ),
        )
        val result = client(transport).fetch("FB-AAAAA-BBBBB", "secret-token")

        assertTrue(result is FeedbackResult.Ok)
        assertEquals(
            "secret-token",
            transport.calls.single().third["X-Feedback-Token"],
        )
        assertTrue(transport.calls.single().third["Authorization"] == null)
    }

    @Test
    fun `401 becomes failed with server message rather than empty success`() = runBlocking {
        val transport = RecordingTransport(FeedbackReply(401, """{"detail":"需要管理员令牌"}"""))
        val result = client(transport).adminList("token")
        assertTrue(result is FeedbackResult.Failed)
        assertEquals(401, (result as FeedbackResult.Failed).code)
        assertEquals("需要管理员令牌", result.message)
    }

    @Test
    fun `429 keeps retry-after so the ui can say when to retry`() = runBlocking {
        val transport = RecordingTransport(
            FeedbackReply(429, """{"detail":"提交过于频繁"}""", retryAfterSeconds = 42),
        )
        val result = client(transport).submit(
            FeedbackDraft(category = "bug", body = "测试正文"),
            "2.1.0",
            34,
            "zh-CN",
        )
        assertTrue(result is FeedbackResult.Failed)
        assertEquals(42L, (result as FeedbackResult.Failed).retryAfterSeconds)
    }

    @Test
    fun `network failure is reported as offline, never as success`() = runBlocking {
        val result = client(RecordingTransport(FeedbackReply(200, "{}"), throwOnCall = true))
            .publicFeed()
        assertTrue(result is FeedbackResult.Offline)
    }

    @Test
    fun `unparseable success body does not crash`() = runBlocking {
        val result = client(RecordingTransport(FeedbackReply(200, "not json"))).policy()
        assertTrue(result is FeedbackResult.Failed)
    }

    @Test
    fun `admin list encodes filter and search`() = runBlocking {
        val transport = RecordingTransport(
            FeedbackReply(200, """{"items":[],"stats":{"total":0}}"""),
        )
        val result = client(transport).adminList("t", status = "open", query = "导出 卡顿")

        assertTrue(result is FeedbackResult.Ok)
        val url = transport.calls.single().second
        assertTrue(url.contains("status=open"))
        assertTrue(url.contains("q=%E5%AF%BC%E5%87%BA+%E5%8D%A1%E9%A1%BF"))
        assertEquals("Bearer t", transport.calls.single().third["Authorization"])
    }
}
