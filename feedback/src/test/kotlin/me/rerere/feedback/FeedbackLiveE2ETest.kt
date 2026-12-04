package me.rerere.feedback

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/**
 * 真实链路端到端：客户端代码 → HTTPS → 已部署服务端（nginx + 容器 + SQLite）。
 *
 * 默认跳过，只有显式给地址和令牌时才跑，避免 CI 依赖外网：
 * ```
 * FEEDBACK_E2E_BASE=https://8.133.167.195/feedback \
 * FEEDBACK_E2E_TOKEN=<#638 管理员令牌> ./gradlew :feedback:test --tests '*LiveE2E*'
 * ```
 * 这里不发任何合成响应：每一步都拿服务端真实返回，失败就红。
 */
class FeedbackLiveE2ETest {
    private val base = System.getenv("FEEDBACK_E2E_BASE").orEmpty()
    private val adminToken = System.getenv("FEEDBACK_E2E_TOKEN").orEmpty()

    @Test
    fun `submit review reply resolve and delete against live server`() = runBlocking {
        assumeTrue("未配置 FEEDBACK_E2E_BASE，跳过真实链路测试", base.isNotBlank())
        assumeTrue("未配置 FEEDBACK_E2E_TOKEN，跳过真实链路测试", adminToken.isNotBlank())

        var credential: String? = null
        val client = FeedbackClient(base, { credential }).apply { adminTokenProvider = { adminToken } }
        val anonymousClient = FeedbackClient(base, { null })

        // 1. 服务端可用
        assertTrue(client.policy().unresolvedDays >= 30)

        // 2. 领一个真实凭证
        credential = client.createSession().credential
        assertTrue(credential!!.startsWith("fbk_"))

        // 3. 带图提交（私密）
        val item = client.submit(
            SubmitRequest(
                type = FeedbackType.BUG,
                title = "E2E 自动联调：记忆召回偶发误匹配",
                body = "这是端到端测试提交，会在测试末尾删除。冷启动后召回框里出现不相关记忆。",
                contact = "e2e@example.com",
                diagnosticsJson = DiagnosticsPayload.preview("2.1.0", 36, "arm64-v8a", 2).toJson(),
                images = listOf(ImagePart("e2e.jpg", jpegBytes())),
            )
        )
        assertTrue(item.no.startsWith("F"))
        assertEquals(1, item.images.size)

        try {
            // 4. 私密：本人可见，匿名读不到，公开流里没有
            val mine = client.myFeed(size = 5)
            assertTrue(mine.items.any { it.no == item.no })
            assertNull(runCatching { anonymousClient.detail(item.no) }.getOrNull())
            // 私密附件对匿名请求同样不可见
            assertNull(runCatching { anonymousClient.downloadImage(item.images.first().url) }.getOrNull())
            assertTrue(client.publicFeed(size = 20).items.none { it.no == item.no })

            // 5. 申请公开 → 审核中仍然不可见
            client.setPublic(item.no, request = true)
            assertTrue(client.detail(item.no).publicState == "pending")
            assertTrue(client.publicFeed(size = 20).items.none { it.no == item.no })

            // 6. 管理员通过审核（同一枚 #638 令牌）
            client.adminPublic(item.no, "approve")
            val published = client.publicFeed(size = 20).items.firstOrNull { it.no == item.no }
            assertNotNull("审核通过后应出现在公开信息流", published)

            // 7. 匿名可读详情，但联系方式与诊断不随公开接口下发
            val anonymous = anonymousClient.detail(item.no)
            assertEquals(item.no, anonymous.no)
            assertNull(anonymous.contact)
            assertNull(anonymous.diagnostics)

            // 8. 管理员回复 + 标记已解决
            client.adminReply(item.no, "已复现，修复会在 2.1.0 发布。", public = true)
            client.adminStatus(item.no, FeedbackStatus.RESOLVED, "2.1.0")
            val resolved = client.detail(item.no)
            assertEquals(FeedbackStatus.RESOLVED, resolved.feedbackStatus)
            assertEquals("2.1.0", resolved.resolvedVersion)
            assertTrue(resolved.hasDeveloperReply)

            // 9. 审核通过后附件才对外可读；本人任何时候都能取
            val imageUrl = resolved.images.first().url
            assertTrue(anonymousClient.downloadImage(imageUrl).isNotEmpty())
            assertTrue(client.downloadImage(imageUrl).isNotEmpty())

            // 10. 删除后真没了（含附件）
            client.delete(item.no)
            assertNull(runCatching { anonymousClient.detail(item.no) }.getOrNull())
            // 私密附件对匿名请求同样不可见
            assertNull(runCatching { anonymousClient.downloadImage(item.images.first().url) }.getOrNull())
            assertNull(runCatching { client.downloadImage(imageUrl) }.getOrNull())
            assertTrue(client.publicFeed(size = 20).items.none { it.no == item.no })
        } finally {
            runCatching { client.adminDelete(item.no) }
        }
    }

    private fun jpegBytes(): ByteArray {
        val image = BufferedImage(160, 120, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = java.awt.Color(90, 60, 100)
        g.fillRect(0, 0, 160, 120)
        g.color = java.awt.Color.WHITE
        g.drawString("RM feedback e2e", 16, 60)
        g.dispose()
        val out = ByteArrayOutputStream()
        ImageIO.write(image, "jpg", out)
        return out.toByteArray()
    }
}
