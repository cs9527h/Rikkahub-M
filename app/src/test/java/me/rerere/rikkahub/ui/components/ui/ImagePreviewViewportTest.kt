package me.rerere.rikkahub.ui.components.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImagePreviewViewportTest {
    @Test
    fun `the request keeps measured pixels in both viewport orientations`() {
        assertEquals(ImagePreviewViewport(1_080, 2_160), imagePreviewViewport(1_080, 2_160))
        assertEquals(ImagePreviewViewport(2_160, 1_080), imagePreviewViewport(2_160, 1_080))
    }

    @Test
    fun `unmeasured and unbounded axes never request an original size decode`() {
        assertNull(imagePreviewViewport(0, 400))
        assertNull(imagePreviewViewport(400, 0))
        assertNull(imagePreviewViewport(-1, 400))
        assertNull(imagePreviewViewport(400, Int.MAX_VALUE))
        assertNull(imagePreviewViewport(Int.MAX_VALUE, 400))
    }

    @Test
    fun `only a settled zoom above the threshold qualifies for detail`() {
        assertNull(imagePreviewDetailCandidate(2, null, scrolling = false))
        assertNull(imagePreviewDetailCandidate(2, 1f, scrolling = false))
        assertNull(imagePreviewDetailCandidate(2, 1.74f, scrolling = false))
        assertEquals(2, imagePreviewDetailCandidate(2, 1.75f, scrolling = false))
        assertEquals(3, imagePreviewDetailCandidate(3, 4f, scrolling = false))
        assertNull(imagePreviewDetailCandidate(2, 4f, scrolling = true))
        assertNull(imagePreviewDetailCandidate(2, Float.NaN, scrolling = false))
    }

    @Test
    fun `small viewports get one two-times tier without changing aspect ratio`() {
        val measured = ImagePreviewViewport(320, 240)
        assertEquals(ImagePreviewViewport(640, 480), measured.detailViewport())
    }

    @Test
    fun `large viewports increase only within pixel and side limits`() {
        val measured = ImagePreviewViewport(1_440, 3_200)
        val detail = measured.detailViewport()
        assertTrue(detail.width > measured.width)
        assertTrue(detail.height > measured.height)
        assertTrue(maxOf(detail.width, detail.height) <= IMAGE_PREVIEW_DETAIL_SIDE)
        assertTrue(detail.width.toLong() * detail.height <= IMAGE_PREVIEW_DETAIL_PIXELS)

        val alreadyAboveLimit = ImagePreviewViewport(4_300, 2_600)
        assertEquals(alreadyAboveLimit, alreadyAboveLimit.detailViewport())
    }
}
