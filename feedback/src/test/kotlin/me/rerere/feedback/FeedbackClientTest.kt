package me.rerere.feedback

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class FeedbackClientTest {
    private lateinit var server: MockWebServer
    private var credential: String? = "fbk_test_credential"
    private var adminToken: String? = "admin-token"

    private fun client(): FeedbackClient {
        val client = FeedbackClient(server.url("/feedback").toString().trimEnd('/'), { credential })
        client.adminTokenProvider = { adminToken }
        return client
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `public feed parses items and keeps query`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """
                {"total":1,"page":1,"size":10,"items":[
                  {"no":"F10255","type":"bug","title":"记忆召回有时会误匹配","body":"偶尔召回不相关内容",
                   "status":"resolved","visibility":"public","public_state":"approved","pinned":false,
                   "helpful":7,"created_at":"2026-12-01T10:00:00Z","updated_at":"2026-12-03T10:00:00Z",
                   "resolved_version":"2.1.0","nickname":"RM 官方","images":[],"messages":[],"is_owner":false}
                ]}
                """.trimIndent()
            ).setHeader("Content-Type", "application/json")
        )

        val page = client().publicFeed(page = 1, size = 10, query = "记忆", type = FeedbackType.BUG)

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertTrue(request.path!!.startsWith("/feedback/v1/feedback?"))
        assertTrue(request.path!!.contains("scope=public"))
        assertTrue(request.path!!.contains("type=bug"))
        assertEquals(1, page.total)
        assertEquals(FeedbackStatus.RESOLVED, page.items.first().feedbackStatus)
        assertEquals("2.1.0", page.items.first().resolvedVersion)
    }

    @Test
    fun `my feed sends credential header`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"total":0,"page":1,"size":10,"items":[]}"""))
        client().myFeed()
        assertEquals("fbk_test_credential", server.takeRequest().getHeader("X-Feedback-Token"))
    }

    @Test
    fun `submit uploads multipart with fields images and progress`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"no":"F10280","type":"feature","title":"希望增加深色模式对比度",
                   "body":"深色模式下部分标签看不清","status":"pending","visibility":"private",
                   "public_state":"none","created_at":"2026-12-04T10:00:00Z","is_owner":true}"""
            )
        )
        val progress = mutableListOf<Float>()
        val item = client().submit(
            SubmitRequest(
                type = FeedbackType.FEATURE,
                title = "希望增加深色模式对比度",
                body = "深色模式下部分标签看不清",
                contact = "dev@example.com",
                diagnosticsJson = DiagnosticsPayload.preview("2.1.0", 36, "arm64-v8a", 2).toJson(),
                images = listOf(ImagePart("shot.jpg", ByteArray(64) { 1 })),
            )
        ) { progress += it }

        val request = server.takeRequest()
        val body = request.body.readUtf8()
        assertEquals("POST", request.method)
        assertTrue(body.contains("""name="type""""))
        assertTrue(body.contains("feature"))
        assertTrue(body.contains("dev@example.com"))
        assertTrue(body.contains("""name="images"; filename="shot.jpg""""))
        assertTrue(body.contains("arm64-v8a"))
        assertEquals("F10280", item.no)
        assertTrue(progress.isNotEmpty() && progress.last() == 1f)
    }

    @Test
    fun `401 maps to unauthorized with server detail`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(401)
                .setBody("""{"detail":"凭证无效，请在「我的」里重新复制反馈凭证"}""")
        )
        try {
            client().myFeed()
            fail("应当抛出 FeedbackException")
        } catch (error: FeedbackException) {
            assertEquals(FeedbackException.Kind.UNAUTHORIZED, error.kind)
            assertEquals("凭证无效，请在「我的」里重新复制反馈凭证", error.message)
        }
    }

    @Test
    fun `429 maps to rate limited and 415 to invalid`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"detail":"提交太频繁"}"""))
        try {
            client().submit(SubmitRequest(FeedbackType.BUG, "标题两个", "正文至少五个字"))
            fail("应当抛出 FeedbackException")
        } catch (error: FeedbackException) {
            assertEquals(FeedbackException.Kind.RATE_LIMITED, error.kind)
        }

        server.enqueue(MockResponse().setResponseCode(415).setBody("""{"detail":"图片无法解析"}"""))
        try {
            client().submit(SubmitRequest(FeedbackType.BUG, "标题两个", "正文至少五个字"))
            fail("应当抛出 FeedbackException")
        } catch (error: FeedbackException) {
            assertEquals(FeedbackException.Kind.INVALID, error.kind)
            assertEquals("图片无法解析", error.message)
        }
    }

    @Test
    fun `network failure is reported not faked`() = runBlocking {
        val dead = FeedbackClient("http://127.0.0.1:1/feedback", { credential })
        try {
            dead.detail("F1")
            fail("应当抛出 FeedbackException")
        } catch (error: FeedbackException) {
            assertEquals(FeedbackException.Kind.NETWORK, error.kind)
        }
    }

    @Test
    fun `admin calls carry bearer token`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"by_status":{},"by_type":{},"pending_public":2,"today":1}"""))
        val stats = client().adminStats()
        assertEquals("Bearer admin-token", server.takeRequest().getHeader("Authorization"))
        assertEquals(2, stats.pendingPublic)
    }

    @Test
    fun `image urls resolve against server base`() {
        val client = client()
        assertEquals(
            server.url("/feedback/v1/images/abc.jpg").toString(),
            client.absoluteUrl("/v1/images/abc.jpg"),
        )
    }

    @Test
    fun `diagnostics preview drops unknown metrics and clamps version`() {
        val payload = DiagnosticsPayload.preview(
            appVersion = "2.1.0-abcdefghijklmnopqrstuvwxyz-very-long",
            sdkMajor = 36,
            abi = "arm64-v8a",
            deviceTier = 2,
            metrics = mapOf("startup_ms" to 812.0, "secret_note" to 1.0),
        )
        assertEquals(32, payload.appVersion!!.length)
        assertEquals(setOf("startup_ms"), payload.metrics.keys)
        assertNotNull(payload.abi)
    }
}
