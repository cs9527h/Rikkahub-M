package me.rerere.mediagen.provider

import me.rerere.mediagen.provider.MediaGenerationProviderSetting.MiniMax
import me.rerere.mediagen.provider.MediaGenerationProviderSetting.OpenRouter
import me.rerere.mediagen.provider.MediaGenerationProviderSetting.Volcengine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回归：自定义请求头在「接口请求」和「下载结果」两条链路上的携带规则。
 * 移植自上游 rikkahub/rikkahub b5a2b6f2dd9e714f1c6f643d86593ebdd86f612f（作者 re-ovo），AGPL-3.0。
 */
class MediaGenerationProviderCustomHeadersTest {

    @Test
    fun customHeadersCarriedOnlyToSameOriginDownloadUrls() {
        val setting = OpenRouter(
            apiKey = "key",
            baseUrl = "https://openrouter.ai/api/v1",
            customHeaders = listOf(
                MediaGenerationCustomHeader("X-Relay-Token", "relay"),
                MediaGenerationCustomHeader("Authorization", "Bearer override"),
            ),
        )

        // 同源（OpenRouter 自己的内容接口）：自定义头照常携带
        assertEquals(
            mapOf("X-Relay-Token" to "relay", "Authorization" to "Bearer override"),
            setting.downloadHeaders("https://openrouter.ai/api/v1/videos/job-1/content?index=0"),
        )
        // 跨源 CDN 直链：自定义头一律不带，不把凭据泄漏给第三方存储节点
        assertTrue(setting.downloadHeaders("https://storage.example.com/video.mp4").isEmpty())
        // scheme / host / port 任一不同都算跨源
        assertTrue(setting.downloadHeaders("http://openrouter.ai/api/v1/videos/job-1/content").isEmpty())
        assertTrue(setting.downloadHeaders("not a url").isEmpty())
    }

    @Test
    fun customAuthorizationOverridesVendorBearerOnSameOrigin() {
        val setting = OpenRouter(
            apiKey = "key",
            baseUrl = "https://openrouter.ai/api/v1",
            customHeaders = listOf(
                MediaGenerationCustomHeader("AUTHORIZATION", "Bearer relay-override"),
            ),
        )

        // 同名（不区分大小写）覆盖厂商内置的 Bearer 头
        assertEquals(
            mapOf("AUTHORIZATION" to "Bearer relay-override"),
            setting.downloadHeaders("https://openrouter.ai/api/v1/videos/job-1/content?index=0"),
        )

        // 没有自定义 Authorization 时，同源下载仍带厂商要求的 Bearer
        val legacy = OpenRouter(apiKey = "key")
        assertEquals(
            mapOf("Authorization" to "Bearer key"),
            legacy.downloadHeaders("https://openrouter.ai/api/v1/videos/job-1/content?index=0"),
        )
    }

    @Test
    fun vendorBearerStillSentToSameOriginForTransitProviders() {
        val minimax = MiniMax(apiKey = "key", baseUrl = "https://api.minimaxi.com/v2")

        // 中转站场景：同源接口仍要凭 API Key 取视频
        assertEquals(
            mapOf("Authorization" to "Bearer key"),
            minimax.downloadHeaders("https://api.minimaxi.com/v2/query/video_generation/job-1"),
        )
        // 官方签名直链（跨源）不带任何头
        assertTrue(minimax.downloadHeaders("https://cdn.minimaxi.com/video.mp4").isEmpty())
    }

    @Test
    fun blankHeaderNamesAreIgnored() {
        val setting = OpenRouter(
            apiKey = "key",
            baseUrl = "https://openrouter.ai/api/v1",
            customHeaders = listOf(
                MediaGenerationCustomHeader("   ", "should-not-appear"),
                MediaGenerationCustomHeader("X-Relay-Token", "relay"),
            ),
        )

        // 空白名头丢掉，但厂商内置的同源 Bearer 仍要带上（自定义头没有覆盖 Authorization）
        assertEquals(
            mapOf("Authorization" to "Bearer key", "X-Relay-Token" to "relay"),
            setting.downloadHeaders("https://openrouter.ai/api/v1/videos/job-1/content"),
        )
    }

    @Test
    fun emptyCustomHeadersKeepLegacyDownloadBehavior() {
        val openRouter = OpenRouter(apiKey = "key")
        // 旧行为：同源带 Bearer，跨源空
        assertEquals(
            mapOf("Authorization" to "Bearer key"),
            openRouter.downloadHeaders("https://openrouter.ai/api/v1/videos/job-1/content"),
        )
        assertTrue(openRouter.downloadHeaders("https://storage.example.com/video.mp4").isEmpty())

        // Volcengine 旧行为：结果地址自带签名，下载不需要额外的头
        val volcengine = Volcengine(apiKey = "key")
        assertTrue(
            volcengine.downloadHeaders("https://ark.cn-beijing.volces.com/api/v3/a.mp4").isEmpty()
        )
    }

    @Test
    fun customHeadersSurviveRoundTripThroughCopyProvider() {
        val setting = OpenRouter(
            apiKey = "key",
            customHeaders = listOf(MediaGenerationCustomHeader("X-Relay-Token", "relay")),
        )

        val copied = setting.copyProvider(
            models = setting.models,
            customHeaders = setting.customHeaders,
        )

        assertEquals(setting.customHeaders, copied.customHeaders)
        assertEquals(
            mapOf("Authorization" to "Bearer key", "X-Relay-Token" to "relay"),
            copied.downloadHeaders("https://openrouter.ai/api/v1/videos/job-1/content"),
        )
    }
}
