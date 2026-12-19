package me.rerere.rikkahub.data.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 不含凭据的备份必须把所有持久化凭据剥掉。这里逐连接组覆盖既有测试没有显式断言的面：
 * 第二个 S3 配置、代理口令、微信读书 Key、MCP OAuth/预置授权凭据、TTS/ASR/图像生成/搜索
 * 服务商 Key 与自定义请求头、Provider OAuth 账号与 Google 私钥。
 */
class PortableSettingsSecretCoverageTest {

    private val input = Json.parseToJsonElement(
        """
        {
          "wereadApiKey": "WEREAD-PRIVATE",
          "uploadS3Config": {"endpoint": "https://s3.example.invalid", "accessKeyId": "AK-PRIVATE",
            "secretAccessKey": "SK-PRIVATE", "bucket": "uploads"},
          "networkSetting": {"proxyUsername": "proxy-user", "proxyPassword": "PROXY-PRIVATE"},
          "searchServices": [{"type": "searxng", "apiKey": "SEARCH-PRIVATE", "password": "SEARCH-PW", "name": "SearXNG"}],
          "ttsProviders": [{"type": "openai", "apiKey": "TTS-PRIVATE", "name": "TTS"}],
          "asrProviders": [{"type": "openai", "apiKey": "ASR-PRIVATE", "name": "ASR"}],
          "mediaGenerationProviders": [{"type": "openai", "apiKey": "MEDIA-PRIVATE",
            "customHeaders": [{"name": "Authorization", "value": "Bearer MEDIA-PRIVATE"}], "name": "MEDIA"}],
          "mcpServers": [{"id": "mcp-1", "commonOptions": {
            "headers": [{"name": "X-Token", "value": "HEADER-PRIVATE"}],
            "oauth": {"accessToken": "OAUTH-ACCESS", "refreshToken": "OAUTH-REFRESH", "clientSecret": "OAUTH-SECRET"},
            "presetAuth": {"headerName": "X-Preset", "credential": {"accessToken": "PRESET-PRIVATE"}}
          }}],
          "providers": [
            {"type": "google", "privateKey": "GOOGLE-PRIVATE", "apiKey": "GOOGLE-KEY", "name": "Google"},
            {"type": "account", "credential": {"accessToken": "ACC-ACCESS", "refreshToken": "ACC-REFRESH"}, "name": "Account"}
          ]
        }
        """.trimIndent()
    ).jsonObject

    private val output: JsonObject = BackupManager.portableSettings(input)

    @Test fun `top-level weread api key is cleared`() {
        assertEquals(JsonPrimitive(""), output["wereadApiKey"])
    }

    @Test fun `second s3 config strips credentials but keeps endpoint and bucket`() {
        val s3 = output["uploadS3Config"]?.jsonObject ?: error("uploadS3Config missing")
        assertNull(s3["accessKeyId"])
        assertNull(s3["secretAccessKey"])
        assertEquals("uploads", s3["bucket"]?.jsonPrimitive?.content)
        assertEquals("https://s3.example.invalid", s3["endpoint"]?.jsonPrimitive?.content)
    }

    @Test fun `proxy password stripped but username kept`() {
        val network = output["networkSetting"]?.jsonObject ?: error("networkSetting missing")
        assertNull(network["proxyPassword"])
        assertEquals("proxy-user", network["proxyUsername"]?.jsonPrimitive?.content)
    }

    @Test fun `search service strips api key and password`() {
        val search = output["searchServices"]?.jsonArray?.first()?.jsonObject ?: error("searchService missing")
        assertNull(search["apiKey"])
        assertNull(search["password"])
        assertEquals("SearXNG", search["name"]?.jsonPrimitive?.content)
    }

    @Test fun `tts and asr provider keys are stripped`() {
        val tts = output["ttsProviders"]?.jsonArray?.first()?.jsonObject ?: error("tts missing")
        val asr = output["asrProviders"]?.jsonArray?.first()?.jsonObject ?: error("asr missing")
        assertNull(tts["apiKey"])
        assertNull(asr["apiKey"])
    }

    @Test fun `media generation provider strips api key and custom header values`() {
        val media = output["mediaGenerationProviders"]?.jsonArray?.first()?.jsonObject ?: error("media missing")
        assertNull(media["apiKey"])
        assertNull(media["customHeaders"])
        assertEquals("MEDIA", media["name"]?.jsonPrimitive?.content)
    }

    @Test fun `mcp server strips oauth tokens, headers and preset credential`() {
        val common = output["mcpServers"]?.jsonArray?.first()?.jsonObject
            ?.get("commonOptions")?.jsonObject ?: error("commonOptions missing")
        assertNull(common["oauth"])
        assertNull(common["headers"])
        val preset = common["presetAuth"]?.jsonObject ?: error("presetAuth should be kept as metadata")
        assertNull(preset["credential"])
        assertEquals("X-Preset", preset["headerName"]?.jsonPrimitive?.content)
    }

    @Test fun `provider google private key and account oauth tokens are stripped`() {
        val providers = output["providers"]?.jsonArray ?: error("providers missing")
        val google = providers.first { it.jsonObject["name"]?.jsonPrimitive?.content == "Google" }.jsonObject
        assertNull(google["privateKey"])
        assertNull(google["apiKey"])
        val account = providers.first { it.jsonObject["name"]?.jsonPrimitive?.content == "Account" }.jsonObject
        assertNull(account["credential"])
    }

    @Test fun `no synthetic secret survives anywhere in the non-credential settings`() {
        val rendered = output.toString()
        for (secret in listOf(
            "WEREAD-PRIVATE", "AK-PRIVATE", "SK-PRIVATE", "PROXY-PRIVATE",
            "SEARCH-PRIVATE", "SEARCH-PW", "TTS-PRIVATE", "ASR-PRIVATE", "MEDIA-PRIVATE",
            "HEADER-PRIVATE", "OAUTH-ACCESS", "OAUTH-REFRESH", "OAUTH-SECRET", "PRESET-PRIVATE",
            "GOOGLE-PRIVATE", "GOOGLE-KEY", "ACC-ACCESS", "ACC-REFRESH",
        )) {
            assertFalse("secret leaked into non-credential backup: $secret", rendered.contains(secret))
        }
    }

    @Test fun `credential-preserving export keeps these secrets intact`() {
        val kept = BackupManager.portableSettings(input, includeCredentials = true).toString()
        for (secret in listOf("AK-PRIVATE", "SK-PRIVATE", "SEARCH-PRIVATE", "MEDIA-PRIVATE", "GOOGLE-PRIVATE")) {
            assertEquals("credential-preserving export should keep $secret", true, kept.contains(secret))
        }
    }
}
