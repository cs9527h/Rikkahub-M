package me.rerere.rikkahub.ui.components.ui

import android.content.Context
import coil3.annotation.ExperimentalCoilApi
import coil3.compose.useExistingImageAsPlaceholder
import coil3.request.ImageRequest
import coil3.size.Precision
import coil3.size.Scale

/** UI preview only. The underlying URI remains the source for original-quality save/export/send. */
@OptIn(ExperimentalCoilApi::class)
internal fun viewportImagePreviewRequest(
    context: Context,
    source: String,
    viewport: ImagePreviewViewport,
): ImageRequest = ImageRequest.Builder(context)
    .data(source)
    .size(viewport.width, viewport.height)
    .scale(Scale.FIT)
    // Do not allocate a larger bitmap to upscale a small original to the viewport.
    .precision(Precision.INEXACT)
    // Keep the previous bitmap and intrinsic bounds while a zoom detail request loads.
    .useExistingImageAsPlaceholder(true)
    .build()
