package me.rerere.rikkahub.ui.theme

import androidx.compose.material3.ColorScheme
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * RM-013：时间戳 / 发送者这层元信息的可读性。
 *
 * 元信息用 `onSurfaceVariant` 按 [RmChatTokens.metaTextAlpha] 合成后压在背景上，
 * 属于小字号正文，按 WCAG 2.2 SC 1.4.3 必须 ≥4.5:1。所有预设主题的明暗两套都要过，
 * 否则「弱化」就变成「看不清」。
 */
class RmMetadataContrastTest {

    private val tokens = RmChatTokens()

    private val themes: List<Pair<String, ColorScheme>> by lazy {
        PresetThemes.flatMap { preset ->
            listOf(
                "${preset.id}/light" to preset.standardLight,
                "${preset.id}/dark" to preset.standardDark,
            )
        }
    }

    private fun assertMetaReadable(
        label: String,
        scheme: ColorScheme,
        backgroundName: String,
        background: androidx.compose.ui.graphics.Color,
    ) {
        val ratio = Contrast.overlayRatio(scheme.onSurfaceVariant, background, tokens.metaTextAlpha)
        assertTrue(
            String.format(
                Locale.US,
                "%s：元信息(onSurfaceVariant@%.2f) 在 %s 上只有 %.2f:1，低于 4.5:1",
                label,
                tokens.metaTextAlpha,
                backgroundName,
                ratio,
            ),
            ratio >= Contrast.TEXT_MIN,
        )
    }

    @Test
    fun metaTextMeetsTextContrastOnEveryPreset() {
        assertTrue("必须覆盖 7 套预设的明暗两套配色", themes.size == 14)
        themes.forEach { (label, scheme) ->
            // 时间戳画在聊天页背景上，菜单里的消息信息画在面板容器上，四种底色都要过
            assertMetaReadable(label, scheme, "surface", scheme.surface)
            assertMetaReadable(label, scheme, "surfaceContainerLow", scheme.surfaceContainerLow)
            assertMetaReadable(label, scheme, "surfaceContainer", scheme.surfaceContainer)
            assertMetaReadable(label, scheme, "surfaceContainerHigh", scheme.surfaceContainerHigh)
        }
    }

    @Test
    fun metadataAlphaIsNotTooWeakToRead() {
        assertTrue(
            "元信息透明度不能低于 ${tokens.metaTextAlphaMin}，否则上面的 4.5:1 断言会失效",
            tokens.metaTextAlpha >= tokens.metaTextAlphaMin,
        )
        assertTrue("元信息透明度必须在 (0,1] 之间", tokens.metaTextAlpha > 0f && tokens.metaTextAlpha <= 1f)
    }

    @Test
    fun metadataHierarchyComesFromSizeNotFadedText() {
        // 元信息的层级靠 labelSmall 与 onSurfaceVariant，而不是把正文压到看不清：
        // 这条断言把「不要用透明度换层级」固定下来，改回半透明会立刻让上面的对比度用例失败。
        val typography = RmTypeScale.applyTo(androidx.compose.material3.Typography())
        assertTrue(
            "元信息字号必须小于正文",
            (typography.labelSmall.fontSize.value) < (typography.bodyLarge.fontSize.value),
        )
        assertTrue(
            "元信息字重不该压过正文的强调变体",
            (typography.labelSmall.fontWeight?.weight ?: 0) <= (typography.bodyLargeEmphasized.fontWeight?.weight ?: 0),
        )
    }
}
