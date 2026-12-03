package me.rerere.rikkahub.ui.components.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class JsonTextContrastTest {
    @Test
    fun `old constant tokens fail on a light sheet and the new light roles pass`() {
        val background = luminance(0xF0F4F8) // Ocean surfaceContainerLow, light
        assertFalse(hasReadableJsonTextContrast(luminance(0xCC7832), background))
        assertFalse(hasReadableJsonTextContrast(luminance(0x6897BB), background))
        verifyBackground(background, listOf(0x116682, 0x4D616C, 0x5D5B7D, 0x171C1F, 0x40484C))
    }

    @Test
    fun `old string token fails on a dark sheet and the new dark roles pass`() {
        val background = luminance(0x252525) // Black surfaceContainerLow, dark
        assertFalse(hasReadableJsonTextContrast(luminance(0x6A8759), background))
        verifyBackground(background, listOf(0xEBEBEB, 0xB5B5B5, 0xEBEBEB, 0xFCFCFC, 0xB5B5B5))
        val oceanBackground = luminance(0x171C1F)
        verifyBackground(oceanBackground, listOf(0x8BD0EF, 0xB4CAD6, 0xC6C2EA, 0xDFE3E7, 0xC0C8CD))
    }

    @Test
    fun `contrast is independent of polarity and rejects near matching custom accents`() {
        assertTrue(hasReadableJsonTextContrast(0f, 1f))
        assertTrue(hasReadableJsonTextContrast(1f, 0f))
        assertFalse(hasReadableJsonTextContrast(0.52f, 0.50f))
        assertFalse(hasReadableJsonTextContrast(0.14f, 0.10f))
    }

    private fun verifyBackground(background: Float, colors: List<Int>) {
        colors.forEach { color ->
            assertTrue(color.toString(16), hasReadableJsonTextContrast(luminance(color), background))
        }
    }

    private fun luminance(rgb: Int): Float {
        fun linear(shift: Int): Double {
            val value = (rgb shr shift and 0xff) / 255.0
            return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
        }
        return (0.2126 * linear(16) + 0.7152 * linear(8) + 0.0722 * linear(0)).toFloat()
    }
}
