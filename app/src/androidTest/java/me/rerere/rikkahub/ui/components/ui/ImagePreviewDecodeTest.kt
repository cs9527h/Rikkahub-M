package me.rerere.rikkahub.ui.components.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.request.SuccessResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ImagePreviewDecodeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun largePreviewFitsViewportAndRepeatLoadsFromCoilMemoryCache() = runBlocking {
        val source = imageFixture(1600, 1000)
        val loader = ImageLoader.Builder(context).build()
        try {
            val viewport = checkNotNull(imagePreviewViewport(320, 240))
            val request = viewportImagePreviewRequest(context, source.absolutePath, viewport)
            val first = loader.execute(request) as SuccessResult

            assertEquals(320, first.image.width)
            assertEquals(200, first.image.height)
            assertEquals(source.absolutePath, request.data)

            val sameViewport = viewportImagePreviewRequest(context, source.absolutePath, viewport)
            val repeat = loader.execute(sameViewport) as SuccessResult
            assertEquals(DataSource.MEMORY_CACHE, repeat.dataSource)
            assertEquals(first.image.width, repeat.image.width)
            assertEquals(first.image.height, repeat.image.height)
        } finally {
            loader.shutdown()
            source.delete()
        }
    }

    @Test
    fun smallOriginalIsNotUpscaledForPreview() = runBlocking {
        val source = imageFixture(48, 30)
        val loader = ImageLoader.Builder(context).build()
        try {
            val viewport = checkNotNull(imagePreviewViewport(320, 240))
            val result = loader.execute(viewportImagePreviewRequest(context, source.absolutePath, viewport)) as SuccessResult
            assertEquals(48, result.image.width)
            assertEquals(30, result.image.height)
        } finally {
            loader.shutdown()
            source.delete()
        }
    }

    @Test
    fun zoomDetailImprovesDecodeWithoutLoadingOriginalAndReusesSameTier() = runBlocking {
        val source = imageFixture(1600, 1000)
        val loader = ImageLoader.Builder(context).build()
        try {
            val baseSize = checkNotNull(imagePreviewViewport(320, 240))
            val base = loader.execute(viewportImagePreviewRequest(context, source.absolutePath, baseSize)) as SuccessResult
            val detailSize = baseSize.detailViewport()
            val request = viewportImagePreviewRequest(context, source.absolutePath, detailSize)
            val detail = loader.execute(request) as SuccessResult

            assertEquals(320, base.image.width)
            assertEquals(640, detail.image.width)
            assertEquals(400, detail.image.height)
            assertEquals(source.absolutePath, request.data)
            val repeat = loader.execute(viewportImagePreviewRequest(context, source.absolutePath, detailSize)) as SuccessResult
            assertEquals(DataSource.MEMORY_CACHE, repeat.dataSource)
            assertEquals(640, repeat.image.width)
        } finally {
            loader.shutdown()
            source.delete()
        }
    }

    private fun imageFixture(width: Int, height: Int): File {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return try {
            bitmap.eraseColor(Color.BLUE)
            File.createTempFile("viewport-preview-", ".jpg", context.cacheDir).also { file ->
                file.outputStream().use { output ->
                    assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output))
                }
            }
        } finally {
            bitmap.recycle()
        }
    }
}
