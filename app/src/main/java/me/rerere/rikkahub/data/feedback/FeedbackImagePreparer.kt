package me.rerere.rikkahub.data.feedback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.common.util.formatExceptionForLog
import java.io.ByteArrayOutputStream

/**
 * #695 截图附件：只接受系统照片选择器给出的图片，解码后重新编码上传。
 *
 * 重新编码会丢掉 EXIF（拍摄时间、机型、GPS 等），尺寸压到长边 1600px 以内，
 * 再按质量阶梯压到 1.5MiB 以下；失败就返回错误，不把原图直接发出去。
 */
object FeedbackImagePreparer {
    private const val TAG = "FeedbackImage"
    private const val MAX_DIMENSION = 1_600
    private const val MAX_BYTES = 1_572_864
    private val QUALITY_STEPS = intArrayOf(88, 76, 64, 52, 40)

    suspend fun prepare(context: Context, uri: Uri): Result<FeedbackAttachmentPayload> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                } ?: error("image_unreadable")
                require(bounds.outWidth > 0 && bounds.outHeight > 0) { "image_unreadable" }

                val options = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, MAX_DIMENSION)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val decoded = context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, options)
                } ?: error("image_unreadable")

                val oriented = applyOrientation(context, uri, decoded)
                val scaled = scaleDown(oriented, MAX_DIMENSION)
                val bytes = compressToLimit(scaled)
                if (scaled !== oriented) scaled.recycle()
                if (oriented !== decoded) oriented.recycle()
                decoded.recycle()
                FeedbackAttachmentPayload("image/jpeg", bytes)
            }.onFailure { Log.w(TAG, formatExceptionForLog("feedback.image.prepare", it)) }
        }

    private fun sampleSize(width: Int, height: Int, maxDimension: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= maxDimension && height / (sample * 2) >= maxDimension) {
            sample *= 2
        }
        return sample
    }

    private fun applyOrientation(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        val matrix = android.graphics.Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }

    private fun scaleDown(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxDimension) return bitmap
        val ratio = maxDimension.toFloat() / longest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * ratio).toInt().coerceAtLeast(1),
            (bitmap.height * ratio).toInt().coerceAtLeast(1),
            true,
        )
    }

    private fun compressToLimit(bitmap: Bitmap): ByteArray {
        for (quality in QUALITY_STEPS) {
            val output = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
            val bytes = output.toByteArray()
            if (bytes.size <= MAX_BYTES) return bytes
        }
        error("attachment_too_large")
    }
}
