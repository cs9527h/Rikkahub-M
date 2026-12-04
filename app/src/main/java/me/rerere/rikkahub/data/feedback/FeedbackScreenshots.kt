package me.rerere.rikkahub.data.feedback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 反馈截图预处理。
 *
 * 关键点不是「压缩」，而是**重新编码**：解码成 Bitmap 再按 JPEG 编码回去，
 * 原图里的 EXIF（GPS、设备型号、拍摄时间）、XMP、缩略图都会消失。
 * 服务端还会再剥一遍，双重保证；客户端这层同时负责方向和尺寸，避免上传几十 MB 的原图。
 */
object FeedbackScreenshots {
    const val MAX_EDGE_PX = 1600
    const val MAX_BYTES = 4 * 1024 * 1024
    const val MAX_COUNT = 3
    private const val JPEG_QUALITY = 85

    data class Prepared(val mime: String, val bytes: ByteArray)

    sealed interface Result {
        data class Ok(val prepared: Prepared) : Result

        data class Rejected(val reason: String) : Result
    }

    suspend fun prepare(context: Context, uri: Uri): Result = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            ?: return@withContext Result.Rejected("无法读取这张图片")

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return@withContext Result.Rejected("这个文件不是可识别的图片")
        }

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight)
        }
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return@withContext Result.Rejected("无法解码这张图片")

        val rotation = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                when (
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                ) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)

        val scaled = scaleDown(decoded)
        val upright = if (rotation == 0f) {
            scaled
        } else {
            Bitmap.createBitmap(
                scaled,
                0,
                0,
                scaled.width,
                scaled.height,
                Matrix().apply { postRotate(rotation) },
                true,
            )
        }

        val out = ByteArrayOutputStream()
        // JPEG 不含透明通道，重新编码即丢掉全部元数据
        val ok = upright.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        if (upright !== scaled) upright.recycle()
        if (scaled !== decoded) scaled.recycle()
        decoded.recycle()

        if (!ok) return@withContext Result.Rejected("图片编码失败")
        val bytes = out.toByteArray()
        if (bytes.size > MAX_BYTES) {
            return@withContext Result.Rejected("图片处理后仍超过 4 MB，请换一张")
        }
        Result.Ok(Prepared("image/jpeg", bytes))
    }

    private fun sampleSize(width: Int, height: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= MAX_EDGE_PX && height / (sample * 2) >= MAX_EDGE_PX) {
            sample *= 2
        }
        return sample
    }

    private fun scaleDown(bitmap: Bitmap): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= MAX_EDGE_PX) return bitmap
        val ratio = MAX_EDGE_PX.toFloat() / longest
        val width = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val height = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }
}
