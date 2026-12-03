package me.rerere.rikkahub.ui.components.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.memory.MemoryCache
import coil3.request.SuccessResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ImagePreviewCacheStressTest {
    @Test
    fun previewCacheStaysBoundedAndReusesRecentFilesAcrossRepeatedPasses() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cache = MemoryCache.Builder()
            .maxSizeBytes(256L * 1024)
            // Check strong cache behavior without assuming when Android clears weak references.
            .weakReferencesEnabled(false)
            .build()
        val loader = ImageLoader.Builder(context).memoryCache { cache }.build()
        val fixtures = mutableListOf<File>()

        suspend fun preview(index: Int): SuccessResult {
            val viewport = checkNotNull(imagePreviewViewport(64, 64))
            return loader.execute(
                viewportImagePreviewRequest(context, fixtures[index].absolutePath, viewport)
            ) as SuccessResult
        }

        try {
            repeat(12) { index ->
                val file = File.createTempFile("preview-cache-", ".jpg", context.cacheDir)
                fixtures += file
                val bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(Color.rgb(index * 19, 48, 120))
                    file.outputStream().use {
                        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it))
                    }
                } finally {
                    bitmap.recycle()
                }
            }

            val first = preview(0)
            val firstKey = checkNotNull(first.memoryCacheKey)
            assertEquals(64, first.image.width)
            assertEquals(64, first.image.height)
            assertTrue(firstKey in cache.keys)
            val entrySize = cache.size
            assertTrue(entrySize > 0L)
            val capacity = 3
            cache.maxSize = capacity * entrySize

            // Insert far more distinct paths than the three-entry budget, twice. On each pass,
            // touch the previous file after loading the current one: this tests reuse after
            // intervening loads while old entries are being evicted.
            repeat(2) { pass ->
                for (index in fixtures.indices) {
                    val current = preview(index)
                    val currentKey = checkNotNull(current.memoryCacheKey)
                    assertEquals(entrySize, current.image.size)
                    assertTrue(currentKey in cache.keys)
                    if (index > 0) {
                        val recent = preview(index - 1)
                        assertEquals("pass $pass, recent preview ${index - 1}",
                            DataSource.MEMORY_CACHE, recent.dataSource)
                    }
                    assertTrue("pass $pass, preview $index exceeds byte budget", cache.size <= cache.maxSize)
                    assertTrue(cache.keys.size <= capacity)
                }

                assertEquals(capacity, cache.keys.size)
                assertEquals(cache.maxSize, cache.size)
                assertTrue(firstKey !in cache.keys)
            }

            val evicted = preview(0)
            assertNotEquals(DataSource.MEMORY_CACHE, evicted.dataSource)
            assertEquals(firstKey, evicted.memoryCacheKey)
            assertTrue(cache.size <= cache.maxSize)
        } finally {
            loader.shutdown()
            fixtures.forEach { it.delete() }
        }
    }
}
