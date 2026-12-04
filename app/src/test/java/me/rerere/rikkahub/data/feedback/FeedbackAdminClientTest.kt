package me.rerere.rikkahub.data.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 管理端的纯逻辑：JSON 解析、错误分类、状态流转。
 *
 * 不联网、不起服务：这些都是 [FeedbackAdminCodec] 与 [FeedbackStatusFlow] 的输入输出，
 * 真链路由 androidTest / 手工联调覆盖。字段名逐字对着服务端 `feedback.py`。
 */
class FeedbackAdminClientTest {

    @Test
    fun `list parses items stats and ignores unknown fields`() {
        val body = """
            {
              "items": [
                {
                  "id": 7,
                  "public_id": "RM-7K3QF2",
                  "category": "bug",
                  "status": "open",
                  "visibility": "private",
                  "created_at": "2026-01-02T03:04:05Z",
                  "updated_at": "2026-01-02T03:04:05Z",
                  "body": "导出时闪退",
                  "app_version": "2.1.0",
                  "sdk_major": 34,
                  "has_contact": true,
                  "attachments": 2,
                  "cursor": 18,
                  "server_side_extra": "被忽略"
                }
              ],
              "stats": {
                "total": 5,
                "by_status": {"open": 3, "replied": 1, "resolved": 1},
                "by_category": {"bug": 4, "ui": 1},
                "attachments": 6,
                "oldest_open": "2026-01-01T00:00:00Z"
              }
            }
        """.trimIndent()

        val page = FeedbackAdminCodec.tickets(body)

        assertEquals(1, page.items.size)
        val item = page.items.first()
        assertEquals(7L, item.id)
        assertEquals("RM-7K3QF2", item.publicId)
        assertEquals(FeedbackCategory.BUG, item.categoryValue)
        assertEquals(FeedbackStatus.OPEN, item.statusValue)
        assertTrue(item.hasContact)
        assertEquals(2, item.attachments)
        assertEquals("导出时闪退", item.body)
        assertEquals(34, item.sdkMajor)

        assertEquals(5, page.stats.total)
        assertEquals(3, page.stats.byStatus["open"])
        assertEquals(1, page.stats.byStatus["replied"])
        assertEquals(1, page.stats.byStatus["resolved"])
        assertEquals(4, page.stats.byCategory["bug"])
        assertEquals(6, page.stats.attachments)
        assertEquals("2026-01-01T00:00:00Z", page.stats.oldestOpen)
    }

    @Test
    fun `list without stats still decodes with defaults`() {
        val page = FeedbackAdminCodec.tickets("""{"items":[]}""")
        assertEquals(0, page.items.size)
        assertEquals(0, page.stats.total)
        assertTrue(page.stats.byStatus.isEmpty())
        assertNull(page.stats.oldestOpen)
    }

    @Test
    fun `list rejects non json payload`() {
        try {
            FeedbackAdminCodec.tickets("<html>502</html>")
            fail("非 JSON 应该抛 AdminApiException")
        } catch (error: AdminApiException) {
            assertEquals(AdminErrorKind.BAD_RESPONSE, error.kind)
        }
    }

    @Test
    fun `detail parses messages contacts and attachments`() {
        val body = """
            {
              "id": 12,
              "public_id": "RM-ABC123",
              "category": "performance",
              "status": "replied",
              "visibility": "public",
              "body": "长对话后掉帧",
              "contact": "dev@example.com",
              "app_version": "2.1.0",
              "sdk_major": 33,
              "created_at": "2026-02-03T04:05:06Z",
              "updated_at": "2026-02-04T05:06:07Z",
              "messages": [
                {"role": "user", "body": "问题描述", "created_at": "2026-02-03T04:05:06Z"},
                {"role": "admin", "body": "已定位", "created_at": "2026-02-04T05:06:07Z"}
              ],
              "attachments": [
                {"id": 3, "mime": "image/jpeg", "size": 10240}
              ],
              "notice": ""
            }
        """.trimIndent()

        val detail = FeedbackAdminCodec.ticket(body)

        assertEquals(12L, detail.id)
        assertEquals("RM-ABC123", detail.publicId)
        assertEquals(FeedbackStatus.REPLIED, detail.statusValue)
        assertEquals("public", detail.visibility)
        assertEquals("dev@example.com", detail.contact)
        assertEquals(2, detail.messages.size)
        assertEquals("admin", detail.messages[1].role)
        assertEquals("已定位", detail.messages[1].body)
        assertEquals(1, detail.attachments.size)
        assertEquals(3L, detail.attachments.first().id)
        assertEquals("image/jpeg", detail.attachments.first().mime)
    }

    @Test
    fun `announcements accept both wrapped object and bare array`() {
        val wrapped = """
            {"items":[{"id":1,"title":"维护通知","body":"今晚 22 点","pinned":true,"published":false}]}
        """.trimIndent()
        val bare = """
            [{"id":2,"title":"版本更新","body":"2.1.0","pinned":false,"published":true}]
        """.trimIndent()

        val fromWrapped = FeedbackAdminCodec.announcements(wrapped)
        assertEquals(1, fromWrapped.size)
        assertEquals("维护通知", fromWrapped.first().title)
        assertTrue(fromWrapped.first().pinned)
        assertEquals(false, fromWrapped.first().published)

        val fromBare = FeedbackAdminCodec.announcements(bare)
        assertEquals(1, fromBare.size)
        assertEquals(2L, fromBare.first().id)
        assertTrue(fromBare.first().published)
    }

    @Test
    fun `http failures map to the right error kind`() {
        assertEquals(
            AdminErrorKind.UNAUTHORIZED,
            FeedbackAdminCodec.failure(401, """{"detail":"missing token"}""").kind,
        )
        assertEquals(
            AdminErrorKind.UNAUTHORIZED,
            FeedbackAdminCodec.failure(403, "forbidden").kind,
        )
        assertEquals(
            AdminErrorKind.RATE_LIMITED,
            FeedbackAdminCodec.failure(429, "too many").kind,
        )
        assertEquals(
            AdminErrorKind.SERVER,
            FeedbackAdminCodec.failure(503, "upstream down").kind,
        )
        assertEquals(
            AdminErrorKind.BAD_RESPONSE,
            FeedbackAdminCodec.failure(422, """{"detail":"body too short"}""").kind,
        )
    }

    @Test
    fun `failure keeps the server detail and status code`() {
        val error = FeedbackAdminCodec.failure(422, """{"detail":"body 太短"}""")
        assertEquals(422, error.statusCode)
        assertEquals("body 太短", error.detail)
        assertNotNull(error.message)
        assertTrue(error.message!!.contains("body 太短"))

        val plain = FeedbackAdminCodec.failure(500, "")
        assertNull(plain.detail)
    }

    @Test
    fun `status flow matches the three wire values the server has`() {
        assertEquals(
            listOf(FeedbackStatus.REPLIED, FeedbackStatus.RESOLVED),
            FeedbackStatusFlow.transitions(FeedbackStatus.OPEN).map { it.target },
        )

        val fromReplied = FeedbackStatusFlow.transitions(FeedbackStatus.REPLIED)
        assertEquals(listOf(FeedbackStatus.RESOLVED, FeedbackStatus.OPEN), fromReplied.map { it.target })
        assertTrue(fromReplied.last().reopen)
        assertTrue(fromReplied.dropLast(1).none { it.reopen })

        val fromResolved = FeedbackStatusFlow.transitions(FeedbackStatus.RESOLVED)
        assertEquals(FeedbackStatus.OPEN, fromResolved.first().target)
        assertTrue(fromResolved.first().reopen)
        assertTrue(fromResolved.none { it.target == FeedbackStatus.RESOLVED })
    }

    @Test
    fun `status wire values stay aligned with the contract`() {
        assertEquals("open", FeedbackStatus.OPEN.wire)
        assertEquals("replied", FeedbackStatus.REPLIED.wire)
        assertEquals("resolved", FeedbackStatus.RESOLVED.wire)
        assertEquals(FeedbackStatus.REPLIED, FeedbackStatus.fromWire("replied"))
        assertEquals(FeedbackStatus.RESOLVED, FeedbackStatus.fromWire("resolved"))
        // 服务端没有的状态值不能被当成另一个状态悄悄参与流转
        assertEquals(FeedbackStatus.OPEN, FeedbackStatus.fromWire("in_progress"))
    }
}
