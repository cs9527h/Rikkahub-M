package me.rerere.rikkahub.ui.components.ui

import androidx.compose.ui.text.style.TextDecoration
import me.rerere.rikkahub.ui.theme.Contrast
import me.rerere.rikkahub.ui.theme.PresetThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorCardContrastTest {
    @Test
    fun recoveryLinkMeetsTextContrastInEveryLightAndDarkPreset() {
        for (preset in PresetThemes) {
            for (dark in listOf(false, true)) {
                val colors = preset.getColorScheme(dark)
                val link = errorCardRecoveryLinkStyle(colors)
                val ratio = Contrast.ratio(link.color, colors.errorContainer)
                assertTrue(
                    "${preset.id} dark=$dark recovery link contrast was $ratio:1",
                    ratio >= Contrast.TEXT_MIN,
                )
                // Retains a non-color indication that the text is actionable.
                assertEquals(TextDecoration.Underline, link.textDecoration)
            }
        }
    }

    @Test
    fun legacyPrimaryWouldFailOnErrorContainerInBothClaudeThemes() {
        val claude = PresetThemes.single { it.id == "claude" }
        for (dark in listOf(false, true)) {
            val colors = claude.getColorScheme(dark)
            assertTrue(Contrast.ratio(colors.primary, colors.errorContainer) < Contrast.TEXT_MIN)
        }
    }
}
