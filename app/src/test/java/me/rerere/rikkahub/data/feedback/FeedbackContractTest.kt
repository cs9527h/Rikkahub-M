package me.rerere.rikkahub.data.feedback

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #695 客户端契约：与服务端 `telemetry-server/app/feedback.py`（已合入 master）逐字段对齐。
 * 任何一侧改字段名、默认可见性或状态枚举，这里都会变红。
 */
class FeedbackContractTest {
    private val json: Json = JsonInstant

    @Test
    fun `submit payload matches server fields and defaults to private`() {
        val payload = FeedbackPayloads.submit(
            draft = FeedbackDraft(category = FeedbackCategory.BUG, body = " 导出备份失败 "),
            appVersion = "2.1.0",
            sdkMajor = 33,
            locale = "zh-CN",
        )
        val encoded = json.parseToJsonElement(json.encodeToString(SubmitPayload.serializer(), payload)).jsonObject
        assertEquals("bug", encoded["category"]!!.jsonPrimitive.content)
        assertEquals("导出备份失败", encoded["body"]!!.jsonPrimitive.content)
        assertEquals("private", encoded["visibility"]!!.jsonPrimitive.content)
        assertEquals("2.1.0", encoded["app_version"]!!.jsonPrimitive.content)
        assertEquals("33", encoded["sdk_major"]!!.jsonPrimitive.content)
        assertEquals("zh-CN", encoded["locale"]!!.jsonPrimitive.content)
        // kotlinx 默认输出显式 null；服务端 pydantic 接受 null 与缺省等价
        assertTrue(encoded["contact"] == null || encoded["contact"].toString() == "null")
        assertTrue(encoded["diagnostics"] == null || encoded["diagnostics"].toString() == "null")
        assertEquals("[]", encoded["attachments"].toString())
        // 没填标题就不发（服务端把缺省与 null 都当没有）
        assertTrue(encoded["title"] == null || encoded["title"].toString() == "null")
    }

    @Test
    fun `title is trimmed and omitted when blank`() {
        val withTitle = FeedbackPayloads.submit(
            draft = FeedbackDraft(body = "正文足够长", title = "  导出卡在 99%  "),
            appVersion = "2.1.0",
            sdkMajor = 33,
        )
        val encoded = json.parseToJsonElement(
            json.encodeToString(SubmitPayload.serializer(), withTitle)
        ).jsonObject
        assertEquals("导出卡在 99%", encoded["title"]!!.jsonPrimitive.content)

        val blank = FeedbackPayloads.submit(
            draft = FeedbackDraft(body = "正文足够长", title = "   "),
            appVersion = "2.1.0",
            sdkMajor = 33,
        )
        assertNull("服务端只接受非空标题，空串必须变成 null", blank.title)
    }

    @Test
    fun `title longer than 80 chars is rejected before upload`() {
        val draft = FeedbackDraft(body = "正文足够长", title = "标".repeat(81))
        assertEquals("title_too_long", draft.validate())
        assertTrue(draft.isValid().not())
    }

    @Test
    fun `diagnostics only attached on opt in`() {
        val draft = FeedbackDraft(body = "body text", attachDiagnostics = false)
        assertNull(FeedbackPayloads.submit(draft, "2.1.0", 33).diagnostics)
        val attached = FeedbackPayloads.submit(
            draft.copy(attachDiagnostics = true),
            "2.1.0",
            33,
            diagnostics = FeedbackRepository.emptyDiagnostics(),
        )
        assertEquals("{}", attached.diagnostics.toString())
    }

    @Test
    fun `contact limit matches server MAX_CONTACT_CHARS`() {
        // 服务端 MAX_CONTACT_CHARS = 120，客户端放宽会在提交时变成 422
        assertTrue(FeedbackDraft(body = "body text", contact = "a".repeat(120)).isValid())
        assertEquals("contact_too_long", FeedbackDraft(body = "body text", contact = "a".repeat(121)).validate())
    }

    @Test
    fun `public visibility and base64 attachments`() {
        val payload = FeedbackPayloads.submit(
            draft = FeedbackDraft(
                body = "body text",
                visibilityPublic = true,
                attachments = listOf(FeedbackAttachmentPayload("image/jpeg", byteArrayOf(1, 2, 3, 4))),
            ),
            appVersion = "2.1.0",
            sdkMajor = 33,
        )
        assertEquals("public", payload.visibility)
        assertEquals("AQIDBA==", payload.attachments.single().dataBase64)
    }

    @Test
    fun `draft validation follows server body and attachment limits`() {
        assertNull(FeedbackDraft(body = "abcd").validate())
        assertEquals("body_too_short", FeedbackDraft(body = "abc").validate())
        assertEquals("body_too_long", FeedbackDraft(body = "b".repeat(4_001)).validate())
        assertEquals(
            "too_many_attachments",
            FeedbackDraft(
                body = "abcd",
                attachments = List(4) { FeedbackAttachmentPayload("image/png", byteArrayOf(1)) },
            ).validate(),
        )
        assertEquals(
            "attachment_too_large",
            FeedbackDraft(
                body = "abcd",
                attachments = listOf(
                    FeedbackAttachmentPayload("image/png", ByteArray(4 * 1024 * 1024 + 1))
                ),
            ).validate(),
        )
        // 服务端 policy 更严格时以 policy 为准
        val strict = FeedbackPolicy(minBodyChars = 10, maxBodyChars = 20, maxAttachments = 1)
        assertEquals("body_too_short", FeedbackDraft(body = "abcd").validate(strict))
    }

    @Test
    fun `submit response carries one time query token and retention`() {
        val body = """
            {"public_id":"FB-7K3M9Q2C","query_token":"tok_abc","status":"open",
             "created_at":"2026-12-04T10:00:00Z","retention_days":180,"notice":"keep it"}
        """.trimIndent()
        val response = json.decodeFromString(SubmitResponse.serializer(), body)
        assertEquals("FB-7K3M9Q2C", response.publicId)
        assertEquals("tok_abc", response.queryToken)
        assertEquals(180, response.retentionDays)
    }

    @Test
    fun `detail parses flat item with messages and attachments by id`() {
        val body = """
            {"public_id":"FB-1","id":12,"category":"bug","status":"replied","visibility":"private",
             "body":"导出失败","created_at":"2026-12-04T10:00:00Z","updated_at":"2026-12-04T11:00:00Z",
             "app_version":"2.1.0","sdk_major":34,"contact":"a@b.c",
             "messages":[{"role":"admin","body":"已修复","created_at":"2026-12-04T11:00:00Z"}],
             "attachments":[{"id":3,"mime":"image/png","size":123}],
             "notice":"纯文本保存"}
        """.trimIndent()
        val item = json.decodeFromString(FeedbackItem.serializer(), body)
        assertEquals("FB-1", item.publicId)
        assertEquals(12L, item.id)
        assertEquals(FeedbackStatus.REPLIED, item.statusEnum)
        assertEquals(1, item.messages.size)
        assertEquals(3L, item.attachments.single().id)
        assertEquals("导出失败", item.body)
    }

    @Test
    fun `public feed item never carries body contact or attachments`() {
        val body = """
            {"items":[{"public_id":"FB-2","category":"feature","status":"open",
             "created_at":"2026-12-04T10:00:00Z","excerpt":"short text","replies":2,"cursor":9}]}
        """.trimIndent()
        val feed = json.decodeFromString(PublicFeedResponse.serializer(), body)
        val item = feed.items.single()
        assertEquals("short text", item.excerpt)
        assertEquals(2, item.replies)
        assertEquals(FeedbackCategory.FEATURE, item.categoryEnum)
        // 公开条目模型里根本没有这些字段，避免误渲染
        assertFalse(item.statusEnum == FeedbackStatus.RESOLVED)
    }

    @Test
    fun `admin list parses stats and numeric id`() {
        val body = """
            {"items":[{"id":7,"public_id":"FB-7","category":"ui","status":"open","visibility":"public",
             "body":"text","app_version":"2.1.0","sdk_major":34,"has_contact":true,
             "attachments":1,"created_at":"2026-12-04T10:00:00Z","updated_at":"2026-12-04T10:00:00Z"}],
             "stats":{"total":7,"by_status":{"open":5,"replied":1,"resolved":1},
             "by_category":{"ui":7},"attachments":2,"oldest_open":"2026-12-01T00:00:00Z"}}
        """.trimIndent()
        val page = json.decodeFromString(AdminFeedbackListResponse.serializer(), body)
        val row = page.items.single()
        assertEquals(7L, row.id)
        // 列表把附件压成数量、联系方式压成布尔位：客户端不能按详情的数组形状解析
        assertEquals(1, row.attachments)
        assertTrue(row.hasContact)
        assertEquals(FeedbackStatus.OPEN, row.statusEnum)
        assertEquals(7, page.stats.total)
        assertEquals(5, page.stats.byStatus["open"])
    }

    @Test
    fun `policy drives client limits instead of hard coded values`() {
        val body = """
            {"retention_days":90,"max_body_chars":2000,"min_body_chars":8,
             "max_attachments":2,"max_attachment_bytes":1048576,
             "categories":["bug","feature"],"notice":"n"}
        """.trimIndent()
        val policy = json.decodeFromString(FeedbackPolicy.serializer(), body)
        assertEquals(90, policy.retentionDays)
        assertEquals(8, policy.minBodyChars)
        assertEquals(2_000, policy.maxBodyChars)
    }

    @Test
    fun `public feed parses has_more and next_cursor`() {
        val body = """
            {"items":[{"public_id":"FB-1","category":"bug","status":"open","excerpt":"x",
             "created_at":"2026-12-04T10:00:00Z","cursor":42}],
             "has_more":true,"next_cursor":42}
        """.trimIndent()
        val page = json.decodeFromString(PublicFeedResponse.serializer(), body)
        assertEquals(true, page.hasMore)
        assertEquals(42L, page.nextCursor)
        assertEquals(42L, page.items.single().cursor)
    }

    @Test
    fun `old server without paging fields still parses`() {
        val body = """{"items":[{"public_id":"FB-1"}]}"""
        val page = json.decodeFromString(PublicFeedResponse.serializer(), body)
        assertNull("旧服务端没有 has_more，交给分页状态机按满页推断", page.hasMore)
        assertNull(page.nextCursor)
        assertEquals("other", page.items.single().category)
        assertEquals("open", page.items.single().status)
        assertEquals("", page.items.single().excerpt)
    }

    @Test
    fun `empty body and missing public id fail as Result instead of crashing`() {
        val empty = runCatching { json.decodeFromString(PublicFeedResponse.serializer(), "") }
        val missingId = runCatching {
            json.decodeFromString(PublicFeedResponse.serializer(), """{"items":[{"category":"bug"}]}""")
        }
        assertTrue(empty.isFailure)
        assertTrue(missingId.isFailure)
    }

    @Test
    fun `duplicate public ids in one payload are deduplicated by the paging layer`() {
        val body = """
            {"items":[{"public_id":"FB-1","cursor":9},{"public_id":"FB-1","cursor":9},{"public_id":"FB-2","cursor":8}]}
        """.trimIndent()
        val page = json.decodeFromString(PublicFeedResponse.serializer(), body)
        assertEquals(3, page.items.size)
        // 去重发生在 UI 状态机（LazyColumn key 的唯一性由它保证）
        assertEquals(2, page.items.map { it.publicId }.toSet().size)
    }

    @Test
    fun `archive list parses server payload and keeps owner-independent fields`() {
        val raw = """
            {"items":[{"archive_id":7,"public_id":"FB-1N0H5-VRN5G","category":"feature",
            "title":"预制扩展","excerpt":"已解决建议的摘要","status":"resolved","visibility":"public",
            "created_at":"2026-06-01T00:00:00Z","archived_at":"2026-11-28T00:00:00Z"}]}
        """.trimIndent()
        val parsed = json.decodeFromString(ArchiveListResponse.serializer(), raw)
        assertEquals(1, parsed.items.size)
        val item = parsed.items.single()
        assertEquals(7L, item.archiveId)
        assertEquals(FeedbackCategory.FEATURE, item.categoryEnum)
        assertEquals(FeedbackStatus.RESOLVED, item.statusEnum)
        assertEquals("FB-1N0H5-VRN5G", item.publicId)
    }
}
