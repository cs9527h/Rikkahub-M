package me.rerere.rikkahub.ui.pages.mediacreation

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import me.rerere.rikkahub.ui.theme.Contrast
import me.rerere.rikkahub.ui.theme.PresetThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaComposerWarningContrastTest {
    @Test
    fun warningPairMeetsTextContrastAcrossPresets() {
        for (preset in PresetThemes) {
            val dark = preset.standardDark
            assertReadable("${preset.id} light", preset.standardLight)
            assertReadable("${preset.id} dark", dark)
            assertReadable("${preset.id} OLED", dark.copy(background = Color.Black, surface = Color.Black))
        }
    }

    @Test
    fun legacyBlackPresetWarningWasBelowTextContrastMinimum() {
        val dark = PresetThemes.single { it.id == "black" }.standardDark
        val oldRatio = Contrast.ratio(dark.error, dark.surfaceContainerLow)
        assertTrue("Legacy Black dark warning was $oldRatio:1", oldRatio < Contrast.TEXT_MIN)
        assertReadable("Black dark", dark)
    }

    private fun assertReadable(label: String, scheme: ColorScheme) {
        val colors = mediaComposerWarningColors(scheme)
        assertEquals(1f, colors.text.alpha, 0f)
        assertEquals(1f, colors.container.alpha, 0f)
        val ratio = Contrast.ratio(colors.text, colors.container)
        assertTrue("$label media composer warning was $ratio:1", ratio >= Contrast.TEXT_MIN)
    }
}
