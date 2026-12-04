package me.rerere.rikkahub.data.feedback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * 截图编码（#695）。
 *
 * 用户选中的图片在这里做三件事，缺一不可：
 * 1. `BitmapFactory` 解码后**重新** `Bitmap.compress(PNG)`：只带走像素，EXIF/XMP/tEXt 等元数据
 *    天然不会进入结果（服务端还会再剥一遍，双保险）；GIF/HEIC 之类也被统一成 PNG。
 * 2. 超过 [MAX_DIMENSION] 的图按比例缩小：既省流量，也让常见的长截图落到单张上限以内。
 * 3. 换算出 base64 后按 [SELF_LIMIT_BYTES] 自检：服务端单张上限是 4 MiB，但 3 张 × 4 MiB 的
 *    base64 会把 16 MiB 的整体请求体顶爆，所以单张先控制在 3 MiB。
 */
object FeedbackScreenshots {
    /** 长边上限：手机截图在这个尺寸下已经能看清文字。 */
    const val MAX_DIMENSION = 1600

    /** 逐级缩小的长边候选，先大后小。 */
    private val DIMENSIONS = intArrayOf(1600, 1200, 900, 700)

    /** 单张自检上限：3 MiB 原始字节（base64 后约 4 MiB）。 */
    const val SELF_LIMIT_BYTES = 3 * 1024 * 1024

    const val MIME_PNG = "image/png"

    /**
     * 读一张图片并转成契约里的附件（[FeedbackAttachmentIn]）。
     * 读不出来或解码失败返回 null，由调用方提示「这张图片读取失败」，不静默丢图。
     */
    suspend fun load(context: Context, uri: Uri): FeedbackAttachmentIn? = withContext(Dispatchers.IO) {
        val source = runCatching {
            context.applicationContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull()
        if (source == null || source.isEmpty()) return@withContext null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(source, 0, source.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

        for (limit in DIMENSIONS) {
            val bitmap = decodeScaled(source, bounds.outWidth, bounds.outHeight, limit) ?: continue
            val png = compressPng(bitmap)
            if (png != null && png.size <= SELF_LIMIT_BYTES) {
                return@withContext FeedbackAttachmentIn(
                    mime = MIME_PNG,
                    dataBase64 = Base64.encodeToString(png, Base64.NO_WRAP),
                )
            }
        }
        null
    }

    /** 按 [maxDimension] 先降采样解码，再精确缩放到目标尺寸。 */
    private fun decodeScaled(source: ByteArray, width: Int, height: Int, maxDimension: Int): Bitmap? {
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(width, height, maxDimension)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(source, 0, source.size, options) ?: return null
        val (targetWidth, targetHeight) = scaledSize(decoded.width, decoded.height, maxDimension)
        if (targetWidth == decoded.width && targetHeight == decoded.height) return decoded
        val scaled = Bitmap.createScaledBitmap(decoded, targetWidth, targetHeight, true)
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    private fun compressPng(bitmap: Bitmap): ByteArray? = runCatching {
        ByteArrayOutputStream().use { output ->
            // PNG 是无损格式，quality 参数会被忽略，但接口要求传。
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            output.toByteArray()
        }
    }.getOrNull()

    /** 解码降采样倍数：2 的幂，且结果长边仍然不小于 [maxDimension]。纯函数，单测覆盖。 */
    internal fun sampleSize(width: Int, height: Int, maxDimension: Int): Int {
        if (width <= 0 || height <= 0 || maxDimension <= 0) return 1
        var sample = 1
        while (width / (sample * 2) >= maxDimension || height / (sample * 2) >= maxDimension) {
            sample *= 2
        }
        return sample
    }

    /** 等比缩到长边不超过 [maxDimension]。纯函数，单测覆盖。 */
    internal fun scaledSize(width: Int, height: Int, maxDimension: Int): Pair<Int, Int> {
        val longest = maxOf(width, height)
        if (longest <= 0 || maxDimension <= 0 || longest <= maxDimension) return width to height
        val ratio = maxDimension.toFloat() / longest
        return (width * ratio).toInt().coerceAtLeast(1) to (height * ratio).toInt().coerceAtLeast(1)
    }
}
