package me.rerere.rikkahub.ui.components.ui

import kotlin.math.sqrt

internal data class ImagePreviewViewport(val width: Int, val height: Int)

/** The pager gives Coil measured pixel bounds, never an original-size fallback. */
internal fun imagePreviewViewport(width: Int, height: Int): ImagePreviewViewport? {
    // Int.MAX_VALUE is the Compose Constraints.Infinity sentinel.
    if (width !in 1 until Int.MAX_VALUE || height !in 1 until Int.MAX_VALUE) return null
    val measured = ImagePreviewViewport(width, height)
    val scale = measured.previewScale(maxScale = 1.0)
    // External/desktop displays can exceed the same decode budget used by the zoom tier.
    return if (scale == 1.0) measured else ImagePreviewViewport(
        (width * scale).toInt().coerceAtLeast(1),
        (height * scale).toInt().coerceAtLeast(1),
    )
}

internal const val IMAGE_PREVIEW_DETAIL_SIDE = 4_096
internal const val IMAGE_PREVIEW_DETAIL_PIXELS = 8_388_608L

/** Only a settled, visibly zoomed page qualifies for the second decode. */
internal fun imagePreviewDetailCandidate(page: Int, scale: Float?, scrolling: Boolean): Int? =
    page.takeIf { !scrolling && scale != null && scale.isFinite() && scale >= 1.75f }

/**
 * A single bounded quality tier for zoom, not a request on every scale change. Very large
 * viewports retain their base resolution rather than requesting an even larger bitmap.
 */
internal fun ImagePreviewViewport.detailViewport(): ImagePreviewViewport {
    val scale = previewScale(maxScale = 2.0)
    return if (scale <= 1.0) this
    else ImagePreviewViewport(
        (width * scale).toInt().coerceAtLeast(width),
        (height * scale).toInt().coerceAtLeast(height),
    )
}

private fun ImagePreviewViewport.previewScale(maxScale: Double): Double = minOf(
    maxScale,
    IMAGE_PREVIEW_DETAIL_SIDE.toDouble() / maxOf(width, height),
    sqrt(IMAGE_PREVIEW_DETAIL_PIXELS.toDouble() / (width.toLong() * height)),
)
