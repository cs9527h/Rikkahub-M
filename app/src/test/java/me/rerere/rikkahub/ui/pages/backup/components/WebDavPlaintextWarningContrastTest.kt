package me.rerere.rikkahub.ui.pages.backup.components

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import me.rerere.rikkahub.ui.theme.Contrast
import me.rerere.rikkahub.ui.theme.PresetThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavPlaintextWarningContrastTest {
    @Test
    fun warningTextMeetsTextContrastInLightDarkAndOledPresets() {
        for (preset in PresetThemes) {
            val dark = preset.standardDark
            // MaterialExpressiveTheme only changes these two roles when AMOLED is on.
            val oled = dark.copy(background = Color.Black, surface = Color.Black)
            assertReadable("${preset.id} light", preset.standardLight)
            assertReadable("${preset.id} dark", dark)
            assertReadable("${preset.id} OLED", oled)
        }
    }

    @Test
    fun legacyWarningWasHardToReadOnTheBlackPresetCard() {
        val dark = PresetThemes.single { it.id == "black" }.standardDark
        val oldRatio = Contrast.ratio(dark.error, dark.surfaceBright)
        assertTrue("Legacy error text on CardGroup surfaceBright was $oldRatio:1", oldRatio < Contrast.TEXT_MIN)
        assertReadable("Black dark", dark)
    }

    private fun assertReadable(label: String, scheme: ColorScheme) {
        val warning = webDavPlaintextWarningColors(scheme)
        assertEquals(1f, warning.text.alpha, 0f)
        assertEquals(1f, warning.container.alpha, 0f)
        val ratio = Contrast.ratio(warning.text, warning.container)
        assertTrue("$label WebDAV plaintext warning was $ratio:1", ratio >= Contrast.TEXT_MIN)
    }
}
