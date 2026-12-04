package me.rerere.rikkahub.data.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 白名单技术诊断与截图尺寸计算的 JVM 单测（#695）。
 *
 * 这两块都是纯函数，不需要模拟器：白名单一旦被塞进设备型号/序列号，
 * 或者缩图算错导致 4 MiB 上限被顶爆，都应该在这里先红。
 */
class FeedbackDiagnosticsTest {

    private val values = linkedMapOf(
        "app_version" to "2.1.0",
        "version_code" to "1234",
        "android_release" to "14",
        "sdk_major" to "34",
        "abi" to "arm64-v8a",
        "locale" to "zh-CN",
        "theme" to "dark",
    )

    @Test
    fun previewShowsEveryWhitelistedField() {
        val text = FeedbackDiagnostics.preview(values)
        values.forEach { (key, value) ->
            assertTrue("预览里应该有 $key", text.contains("$key: $value"))
        }
        assertTrue(text.contains("7 项"))
    }

    @Test
    fun whitelistHasNoDeviceIdentifiers() {
        // 白名单的键名就是承诺：设备型号、序列号、安装 ID、IP 一个都不许出现
        val forbidden = listOf("model", "device", "serial", "imei", "ip", "mac", "fingerprint")
        FeedbackDiagnostics.FIELDS.forEach { field ->
            forbidden.forEach { bad ->
                assertFalse("白名单里不该出现 $bad：$field", field.lowercase().contains(bad))
            }
        }
        assertTrue(FeedbackDiagnostics.FIELDS.contains("sdk_major"))
        // 服务端 diagnostics 上限 40 项，这里远低于上限
        assertTrue(FeedbackDiagnostics.FIELDS.size <= 40)
    }

    @Test
    fun previewToleratesBlankValues() {
        val text = FeedbackDiagnostics.preview(mapOf("abi" to ""))
        assertTrue(text.contains("abi: 未知"))
    }

    @Test
    fun sampleSizeNeverDropsBelowTarget() {
        assertEquals(1, FeedbackScreenshots.sampleSize(1080, 2400, 1600))
        assertEquals(2, FeedbackScreenshots.sampleSize(4000, 2000, 1600))
        assertEquals(1, FeedbackScreenshots.sampleSize(0, 0, 1600))
    }

    @Test
    fun scaledSizeKeepsAspectRatioAndCapsLongEdge() {
        assertEquals(800 to 1600, FeedbackScreenshots.scaledSize(1080, 2160, 1600))
        assertEquals(900 to 1600, FeedbackScreenshots.scaledSize(1080, 1920, 1600))
        // 本来就比上限小：原样返回，不放大
        assertEquals(720 to 1280, FeedbackScreenshots.scaledSize(720, 1280, 1600))
        // 极端宽高比也不会算出 0
        assertTrue(FeedbackScreenshots.scaledSize(20000, 3, 1600).second >= 1)
    }
}
