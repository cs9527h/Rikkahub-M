package me.rerere.rikkahub.ui.pages.mediacreation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import me.rerere.rikkahub.ui.theme.Contrast
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaThumbnailLabelContrastTest {
    @Test
    fun smallThumbnailLabelsMeetTextContrastOverWhiteGrayAndBlack() {
        for (pixel in listOf(Color.White, Color(0xFF808080), Color.Black)) {
            val background = MediaThumbnailLabelScrim.compositeOver(pixel)
            val foreground = MediaThumbnailLabelForeground.compositeOver(background)
            val ratio = Contrast.ratio(foreground, background)
            assertTrue("Thumbnail pixel $pixel produced contrast $ratio:1", ratio >= Contrast.TEXT_MIN)
        }
    }

    @Test
    fun legacyHalfOpacityScrimFailsSmallTextContrastOverWhite() {
        val background = Color.Black.copy(alpha = 0.5f).compositeOver(Color.White)
        assertTrue(Contrast.ratio(Color.White, background) < Contrast.TEXT_MIN)
    }
}
