package me.rerere.rikkahub.data.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * 契约解析与错误分类的 JVM 单测（#695 用户端）。
 *
 * 这里覆盖的是「服务端说了什么，客户端怎么理解」的那一层：
 * 未知字段忽略、缺省值兜底、错误分类是否够细、日志里有没有凭证。
 * 网络本身不在这里测（本机没有可用的反馈路由），真实链路在 CI 的服务端 pytest 里。
 */
class FeedbackClientTest {

    @Test
    fun announcementsIgnoreUnknownFieldsAndUseDefaults() {
        val body = """
            {"items":[{"id":7,"title":"维护公告","body":"今晚 22:00 维护","pinned":true,
              "updated_at":"2026-01-02T03:04:05Z","editor":"service","extra":{"a":1}},
             {"id":8,"title":"新版本","body":"2.1.0 已发布"}]}
        """.trimIndent()

        val items = decodeAnnouncements(body)

        assertEquals(2, items.size)
        assertEquals("维护公告", items[0].title)
        assertTrue(items[0].pinned)
        assertEquals("2026-01-02T03:04:05Z", items[0].updatedAt)
        // 缺省值：没写 pinned 就是 false，没写 updated_at 就是空串
        assertFalse(items[1].pinned)
        assertEquals("", items[1].updatedAt)
        assertTrue(items[1].published)
    }

    @Test
    fun announcementsAcceptBareArray() {
        val items = decodeAnnouncements("""[{"id":1,"title":"公告","body":""}]""")
        assertEquals(1, items.size)
        assertEquals("公告", items[0].title)
    }

    @Test
    fun announcementsWithBrokenPayloadSurfaceMalformed() {
        val error = runCatching { decodeAnnouncements("""{"items":[{"body":"缺 id 和 title"}]}""") }
            .exceptionOrNull()
        assertTrue(error is FeedbackException)
        assertEquals(FeedbackErrorKind.MALFORMED, (error as FeedbackException).kind)
    }

    @Test
    fun errorDetailReadsFastApiDetail() {
        assertEquals("正文太短", errorDetail("""{"detail":"正文太短"}"""))
        assertEquals("备用文案", errorDetail("""{"error":"备用文案"}"""))
        // FastAPI 422 的 detail 是数组
        assertEquals(
            "body: 最少 4 个字；attachments: 最多 3 个",
            errorDetail(
                """{"detail":[{"loc":["body"],"msg":"body: 最少 4 个字"},
                   {"loc":["attachments"],"msg":"attachments: 最多 3 个"}]}"""
            ),
        )
        // 不是 JSON 就退回原文（截断到 200），不要空着不提示
        assertEquals("Bad Gateway", errorDetail("Bad Gateway"))
        assertNull(errorDetail("   "))
    }

    @Test
    fun httpFailuresAreClassifiedForTheUser() {
        val revoked = classifyHttpFailure(403, credentialScoped = true)
        assertEquals(FeedbackErrorKind.CREDENTIAL_INVALID, revoked.kind)
        assertEquals(403, revoked.status)

        // 非凭证作用域的 404 不当成凭证失效
        assertEquals(FeedbackErrorKind.UNKNOWN, classifyHttpFailure(404).kind)
        assertEquals(
            FeedbackErrorKind.CREDENTIAL_INVALID,
            classifyHttpFailure(404, credentialScoped = true).kind,
        )

        val limited = classifyHttpFailure(429, retryAfterSeconds = 42)
        assertEquals(FeedbackErrorKind.RATE_LIMITED, limited.kind)
        assertEquals(42L, limited.retryAfterSeconds)
        assertTrue(limited.message.contains("42"))

        val rejected = classifyHttpFailure(422, detail = "正文至少 4 个字")
        assertEquals(FeedbackErrorKind.REJECTED, rejected.kind)
        assertEquals("正文至少 4 个字", rejected.message)

        assertEquals(FeedbackErrorKind.REJECTED, classifyHttpFailure(413).kind)
        assertEquals(FeedbackErrorKind.TIMEOUT, classifyHttpFailure(408).kind)
        assertEquals(FeedbackErrorKind.SERVER, classifyHttpFailure(503).kind)
        assertTrue(classifyHttpFailure(500).message.contains("500"))
    }

    @Test
    fun ioFailuresAreClassified() {
        assertEquals(
            FeedbackErrorKind.TIMEOUT,
            classifyIoFailure(SocketTimeoutException("timeout")).kind,
        )
        assertEquals(FeedbackErrorKind.OFFLINE, classifyIoFailure(UnknownHostException("dns")).kind)
        assertEquals(FeedbackErrorKind.OFFLINE, classifyIoFailure(ConnectException("refused")).kind)
        assertEquals(FeedbackErrorKind.UNKNOWN, classifyIoFailure(IOException("socket closed")).kind)
    }

    @Test
    fun announcementsSortPinnedFirstThenNewest() {
        val sorted = sortAnnouncements(
            listOf(
                FeedbackAnnouncement(id = 1L, title = "旧", body = "", updatedAt = "2026-01-01T00:00:00Z"),
                FeedbackAnnouncement(id = 2L, title = "新", body = "", updatedAt = "2026-03-01T00:00:00Z"),
                FeedbackAnnouncement(
                    id = 3L,
                    title = "置顶",
                    body = "",
                    pinned = true,
                    updatedAt = "2025-12-01T00:00:00Z",
                ),
            )
        )
        assertEquals(listOf(3L, 2L, 1L), sorted.map { it.id })
    }

    @Test
    fun announcementsFilterIgnoresCaseAndBlank() {
        val items = listOf(
            FeedbackAnnouncement(id = 1L, title = "Backup 说明", body = "导出与恢复"),
            FeedbackAnnouncement(id = 2L, title = "其它", body = "无"),
        )
        assertEquals(2, filterAnnouncements(items, "  ").size)
        assertEquals(listOf(1L), filterAnnouncements(items, "backup").map { it.id })
        assertEquals(listOf(1L), filterAnnouncements(items, "导出").map { it.id })
    }

    @Test
    fun timestampsShowDateAndMinute() {
        assertEquals("2026-01-02 03:04", displayTimestamp("2026-01-02T03:04:05Z"))
        assertEquals("2026-01-02", displayTimestamp("2026-01-02"))
        assertEquals("", displayTimestamp("  "))
    }

    @Test
    fun failureLogLineCarriesNoCredential() {
        // query_token 是查询/补充/删除的唯一凭据。日志行的签名里根本不该有它的位置：
        // 这里用一条真实形状的凭证做断言，防止以后有人「顺手」把整个请求拼进日志。
        val credential = "qt_9f2c8b4e7a1d4c6f8b0e2a4c6d8e0f1a"
        val line = FeedbackLog.failure(
            operation = "ticket",
            error = FeedbackException(FeedbackErrorKind.CREDENTIAL_INVALID, status = 403),
        )
        assertFalse(line.contains(credential))
        assertFalse(line.contains("9f2c8b4e"))
        assertTrue(line.contains("feedback.ticket failed kind=CREDENTIAL_INVALID status=403"))
    }

    @Test
    fun statusAndCategoryWireValuesMatchServer() {
        assertEquals("replied", FeedbackStatus.fromWire("replied").wire)
        assertEquals("resolved", FeedbackStatus.fromWire("resolved").wire)
        // 未知值不允许崩：落到 open / other
        assertEquals(FeedbackStatus.OPEN, FeedbackStatus.fromWire("tombstone"))
        assertEquals(FeedbackCategory.OTHER, FeedbackCategory.fromWire("nonsense"))
    }

    @Test
    fun ticketDecodesPartialPayloadWithDefaults() {
        val ticket = runCatching {
            // 契约里 FeedbackTicket 没有 decode 入口，用与页面相同的 Json 配置走一遍
            kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                .decodeFromString(FeedbackTicket.serializer(), """{"public_id":"FB-1","body":"描述","status":"replied"}""")
        }.getOrThrow()

        assertEquals("FB-1", ticket.publicId)
        assertEquals(FeedbackStatus.REPLIED, ticket.statusValue)
        assertTrue(ticket.messages.isEmpty())
        assertTrue(ticket.attachments.isEmpty())
        assertEquals(FeedbackVisibility.PRIVATE.wire, ticket.visibility)
    }
}
