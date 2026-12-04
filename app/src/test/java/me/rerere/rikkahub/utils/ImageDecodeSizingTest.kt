package me.rerere.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-005 / RM-006：图片解码尺寸计算的纯逻辑用例。
 *
 * 这些断言对应「按显示尺寸解码」的真实约束：
 * - 缩略图只按显示高度解码，不再退回原图尺寸；
 * - 长边上限（8000px 发送上限 / 2048px 显示上限）永远生效；
 * - 采样倍数是 2 的幂且不会小于 1；
 * - 一万条消息规模下计算只是一次整数运算，不持有任何状态（压力型用例）。
 */
class ImageDecodeSizingTest {
    @Test
    fun `thumbnail box decodes by display height not by source size`() {
        // 72dp 缩略图在 3x 屏上是 216px；1080px 宽屏下解码盒 = 864x216
        val box = ImageDecodeSizing.displayBox(fixedHeightPx = 216, maxWidthPx = 1080)
        assertEquals(864, box.width)
        assertEquals(216, box.height)
        // 原图 8000x6000 ARGB_8888 ≈ 183MB；缩略图 RGB_565 ≈ 373KB
        val source = ImageDecodeSizing.DecodeBox(8000, 6000)
        assertTrue(source.estimatedArgb8888Bytes() > 180_000_000)
        assertTrue(box.estimatedRgb565Bytes() < 400_000)
    }

    @Test
    fun `thumbnail box is limited by available width`() {
        val box = ImageDecodeSizing.displayBox(fixedHeightPx = 300, maxWidthPx = 320)
        assertEquals(320, box.width)
        assertEquals(300, box.height)
    }

    @Test
    fun `full width image box is capped by the display long edge`() {
        // 高自适应（Markdown 图片）：宽度按屏幕，长边不超过 2048
        val on4kScreen = ImageDecodeSizing.displayBox(fixedHeightPx = null, maxWidthPx = 3840)
        assertEquals(ImageDecodeSizing.MAX_DISPLAY_EDGE, on4kScreen.longEdge)
        assertTrue(on4kScreen.longEdge <= ImageDecodeSizing.MAX_DISPLAY_EDGE)

        val onPhone = ImageDecodeSizing.displayBox(fixedHeightPx = null, maxWidthPx = 1080)
        assertEquals(1080, onPhone.width)
    }

    @Test
    fun `degenerate inputs never produce empty boxes`() {
        listOf(
            ImageDecodeSizing.displayBox(fixedHeightPx = 0, maxWidthPx = 0),
            ImageDecodeSizing.displayBox(fixedHeightPx = -100, maxWidthPx = -1),
            ImageDecodeSizing.displayBox(fixedHeightPx = Int.MAX_VALUE, maxWidthPx = Int.MAX_VALUE),
        ).forEach { box ->
            assertTrue(box.width >= 1)
            assertTrue(box.height >= 1)
            assertTrue(box.longEdge <= ImageDecodeSizing.MAX_DISPLAY_EDGE)
        }
    }

    @Test
    fun `long edge clamp preserves aspect ratio and never upscales`() {
        val shrink = ImageDecodeSizing.clampToLongEdge(16000, 4000, ImageDecodeSizing.MAX_UPLOAD_EDGE)
        assertEquals(ImageDecodeSizing.MAX_UPLOAD_EDGE, shrink.width)
        assertEquals(2000, shrink.height)

        val untouched = ImageDecodeSizing.clampToLongEdge(1200, 900)
        assertEquals(1200, untouched.width)
        assertEquals(900, untouched.height)
    }

    @Test
    fun `inSampleSize is a power of two that keeps both edges at or above the target`() {
        assertEquals(1, ImageDecodeSizing.inSampleSize(1200, 900, 1200, 900))
        assertEquals(2, ImageDecodeSizing.inSampleSize(1080, 2160, 540, 1080))
        listOf(
            ImageDecodeSizing.inSampleSize(8000, 6000, 216, 216),
            ImageDecodeSizing.inSampleSize(8000, 6000, 1080, 1080),
            ImageDecodeSizing.inSampleSize(1, 1, 1, 1),
        ).forEach { sample ->
            assertTrue("sample=$sample", sample >= 1)
            assertEquals("sample=$sample", 0, sample and (sample - 1))
        }
        // 8000 -> 216：/16 = 500、/32 = 250，取 16（不能解到比目标更小）
        assertEquals(16, ImageDecodeSizing.inSampleSize(8000, 6000, 216, 216))
    }

    @Test
    fun `capped sampling keeps the long edge under the cap`() {
        // 12000px 内联图片按 8000 上限降采样，必须真的降到上限内
        assertEquals(2, ImageDecodeSizing.inSampleSizeCapped(12000, 9000))
        assertEquals(1, ImageDecodeSizing.inSampleSizeCapped(8000, 6000))
        assertEquals(4, ImageDecodeSizing.inSampleSizeCapped(32000, 24000))
        val sample = ImageDecodeSizing.inSampleSizeCapped(12000, 9000)
        assertTrue(maxOf(12000 / sample, 9000 / sample) <= ImageDecodeSizing.MAX_UPLOAD_EDGE)
    }

    @Test
    fun `sampling stays stable across a ten thousand message conversation`() {
        // RM-006 压力型用例：一万条消息的缩略图尺寸计算不累积状态、每次结论一致
        var totalBytes = 0L
        repeat(10_000) { index ->
            val box = ImageDecodeSizing.displayBox(
                fixedHeightPx = 216,
                maxWidthPx = if (index % 2 == 0) 1080 else 1440,
            )
            totalBytes += box.estimatedRgb565Bytes()
            assertTrue(box.longEdge <= ImageDecodeSizing.MAX_DISPLAY_EDGE)
        }
        // 一万张缩略图的理论上限（按最大盒 864x216 × 2 字节），远小于逐张解原图
        assertTrue(totalBytes <= 10_000L * 864L * 216L * 2L)
        assertTrue(totalBytes < 4_000_000_000L)
    }

    @Test
    fun `repeated sizing calls are deterministic and keep no per-call state`() {
        // RM-005：重复加载同一批图片时，尺寸/采样结论必须逐次一致，不能有隐藏缓存或可变状态累积。
        repeat(50) {
            val boxA = ImageDecodeSizing.displayBox(fixedHeightPx = 216, maxWidthPx = 1080)
            val boxB = ImageDecodeSizing.displayBox(fixedHeightPx = 216, maxWidthPx = 1080)
            assertEquals(boxA, boxB)
            assertEquals(
                ImageDecodeSizing.inSampleSize(8000, 6000, 216, 216),
                ImageDecodeSizing.inSampleSize(8000, 6000, 216, 216),
            )
        }
    }
}
