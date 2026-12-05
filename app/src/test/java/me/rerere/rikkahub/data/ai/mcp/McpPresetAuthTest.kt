package me.rerere.rikkahub.data.ai.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * 预制凭据注入位置回归。
 *
 * 2.1.0 的 GitHub 认证坏在“清单写了要 PAT，却没有把凭据放进请求”，于是永远 401；
 * 这里按各家官方文档锁住注入位置（header / query / path 三种机制都保留覆盖），
 * 避免以后再把凭据拼错位置。
 */
class McpPresetAuthTest {

    private fun server(
        url: String,
        auth: McpPresetAuth? = null,
        headers: List<Pair<String, String>> = emptyList(),
        oauth: McpOAuthState? = null,
    ) = McpServerConfig.StreamableHTTPServer(
        id = Uuid.parse("00000000-0000-0000-0000-000000000001"),
        commonOptions = McpCommonOptions(
            name = "test",
            headers = headers,
            presetAuth = auth,
            oauth = oauth,
        ),
        url = url,
    )

    @Test
    fun `github pat is injected as Authorization Bearer header`() {
        val auth = McpPresetAuth(
            presetId = "mcp.github",
            mode = McpPresetAuth.MODE_PAT,
            credential = "ghp_demo",
            headerName = "Authorization",
            headerPrefix = "Bearer ",
        )
        val headers = server("https://api.githubcopilot.com/mcp/", auth).resolvedRequestHeaders()
        assertEquals(listOf("Authorization" to "Bearer ghp_demo"), headers)
        val config = server("https://api.githubcopilot.com/mcp/", auth)
        assertEquals("https://api.githubcopilot.com/mcp/", config.resolvedUrl)
    }

    @Test
    fun `exa api key is injected as x-api-key header`() {
        val auth = McpPresetAuth(
            presetId = "mcp.exa",
            mode = McpPresetAuth.MODE_API_KEY,
            credential = "exa-demo",
            headerName = "x-api-key",
        )
        val headers = server("https://mcp.exa.ai/mcp", auth).resolvedRequestHeaders()
        assertEquals(listOf("x-api-key" to "exa-demo"), headers)
    }

    @Test
    fun `tavily api key is injected as Authorization Bearer header`() {
        val auth = McpPresetAuth(
            presetId = "mcp.tavily",
            mode = McpPresetAuth.MODE_API_KEY,
            credential = "tvly-demo",
            headerName = "Authorization",
            headerPrefix = "Bearer ",
        )
        val headers = server("https://mcp.tavily.com/mcp/", auth).resolvedRequestHeaders()
        assertEquals(listOf("Authorization" to "Bearer tvly-demo"), headers)
    }

    @Test
    fun `firecrawl api key is injected as Authorization Bearer header`() {
        val auth = McpPresetAuth(
            presetId = "mcp.firecrawl",
            mode = McpPresetAuth.MODE_API_KEY,
            credential = "fc-demo",
            headerName = "Authorization",
            headerPrefix = "Bearer ",
        )
        val headers = server("https://mcp.firecrawl.dev/v2/mcp", auth).resolvedRequestHeaders()
        assertEquals(listOf("Authorization" to "Bearer fc-demo"), headers)
    }

    @Test
    fun `query parameter mechanism still appends encoded key`() {
        val auth = McpPresetAuth(
            presetId = "synthetic.query",
            mode = McpPresetAuth.MODE_API_KEY,
            credential = "key with space",
            queryParam = "apiKey",
        )
        val url = server("https://example.com/mcp", auth).resolvedUrl
        assertEquals("https://example.com/mcp?apiKey=key+with+space", url)
    }

    @Test
    fun `url template mechanism still replaces placeholder`() {
        val auth = McpPresetAuth(
            presetId = "synthetic.template",
            mode = McpPresetAuth.MODE_API_KEY,
            credential = "demo",
            urlTemplate = "https://example.com/{key}/mcp",
        )
        assertEquals(
            "https://example.com/demo/mcp",
            server("https://example.com/mcp", auth).resolvedUrl,
        )
    }

    @Test
    fun `missing credential blocks connection instead of firing 401`() {
        val auth = McpPresetAuth(
            presetId = "mcp.github",
            mode = McpPresetAuth.MODE_PAT,
            credential = null,
            headerName = "Authorization",
            headerPrefix = "Bearer ",
            credentialRequired = true,
        )
        val config = server("https://api.githubcopilot.com/mcp/", auth)
        assertTrue(config.missingCredential)
        assertEquals(McpConfigIssue.MISSING_CREDENTIAL, config.configIssue())
    }

    @Test
    fun `optional credential does not block keyless services`() {
        val auth = McpPresetAuth(
            presetId = "mcp.firecrawl",
            mode = McpPresetAuth.MODE_API_KEY,
            credential = null,
            headerName = "Authorization",
            headerPrefix = "Bearer ",
            credentialRequired = false,
        )
        val config = server("https://mcp.firecrawl.dev/v2/mcp", auth)
        assertFalse(config.missingCredential)
        assertNull(config.configIssue())
    }

    @Test
    fun `user Authorization header is not overwritten by preset credential`() {
        val auth = McpPresetAuth(
            presetId = "mcp.github",
            mode = McpPresetAuth.MODE_PAT,
            credential = "preset",
            headerName = "Authorization",
            headerPrefix = "Bearer ",
        )
        val config = server(
            "https://api.githubcopilot.com/mcp/",
            auth,
            headers = listOf("Authorization" to "Bearer user-own"),
        )
        assertEquals(listOf("Authorization" to "Bearer user-own"), config.resolvedRequestHeaders())
    }

    @Test
    fun `blank url and non http url are reported as config issues`() {
        assertEquals(McpConfigIssue.MISSING_URL, server("").configIssue())
        assertEquals(McpConfigIssue.INVALID_URL, server("ftp://example.com").configIssue())
    }

    @Test
    fun `error text never echoes the preset credential`() {
        val auth = McpPresetAuth(
            presetId = "mcp.exa",
            mode = McpPresetAuth.MODE_API_KEY,
            credential = "exa-secret-key",
            queryParam = "exaApiKey",
        )
        val config = server("https://mcp.exa.ai/mcp", auth)
        // Ktor 的错误消息经常整段带上请求 URL，query 里的 Key 就这样进了详情与剪贴板
        val thrown = IllegalStateException("request failed: " + config.resolvedUrl)
        val error = McpStatus.Error.from(thrown).redactedFor(config)

        assertFalse("错误摘要里不能有明文凭据", error.message.contains("exa-secret-key"))
        assertTrue("凭据应被替换成占位符", error.message.contains(MCP_REDACTED_CREDENTIAL))
        assertTrue(error.detail?.contains("exa-secret-key") != true)
    }

    @Test
    fun `redaction without preset credential keeps the message intact`() {
        val plain = server("https://example.com/mcp")
        val error = McpStatus.Error("boom", "detail").redactedFor(plain)
        assertEquals("boom", error.message)
        assertEquals("detail", error.detail)
    }

    @Test
    fun `credential is masked in toString`() {
        val auth = McpPresetAuth(credential = "ghp_super_secret")
        val text = auth.toString()
        assertFalse("日志不能出现明文凭据", text.contains("ghp_super_secret"))
        assertTrue(text.contains("***"))
    }
}
