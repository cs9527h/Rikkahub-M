package me.rerere.rikkahub.ui.components.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ImagePreviewBaseDecodeBudgetTest {
    @Test fun fiveKBaseDecodeUsesExistingBudgetInBothOrientations() {
        val landscape = checkNotNull(imagePreviewViewport(5_120, 2_880))
        val portrait = checkNotNull(imagePreviewViewport(2_880, 5_120))
        assertEquals(ImagePreviewViewport(landscape.height, landscape.width), portrait)
        assertWithinDecodeBudget(landscape)
        assertWithinDecodeBudget(portrait)
        assertWithinDecodeBudget(landscape.detailViewport())
        assertWithinDecodeBudget(portrait.detailViewport())
        // A proportional FIT box may only lose the last pixel when rounded down.
        assertTrue(abs(landscape.width * 2_880L - landscape.height * 5_120L) <= 5_120L)
        assertTrue(landscape.width < 5_120 && landscape.height < 2_880)
        println("Base viewport 5120x2880 -> ${landscape.width}x${landscape.height}: " +
            "${landscape.width.toLong() * landscape.height} requested pixels")
    }

    @Test fun respectsBothPixelAndSideBoundsWithoutUpscalingSmallWindows() {
        assertEquals(ImagePreviewViewport(4_096, 2_048), imagePreviewViewport(4_096, 2_048))
        assertEquals(ImagePreviewViewport(720, 1_280), imagePreviewViewport(720, 1_280))
        assertEquals(ImagePreviewViewport(4_096, 1), imagePreviewViewport(Int.MAX_VALUE - 1, 1))
        assertWithinDecodeBudget(checkNotNull(imagePreviewViewport(Int.MAX_VALUE - 1, Int.MAX_VALUE - 1)))
    }

    private fun assertWithinDecodeBudget(viewport: ImagePreviewViewport) {
        assertTrue(viewport.width in 1..IMAGE_PREVIEW_DETAIL_SIDE)
        assertTrue(viewport.height in 1..IMAGE_PREVIEW_DETAIL_SIDE)
        assertTrue(viewport.width.toLong() * viewport.height <= IMAGE_PREVIEW_DETAIL_PIXELS)
    }
}
