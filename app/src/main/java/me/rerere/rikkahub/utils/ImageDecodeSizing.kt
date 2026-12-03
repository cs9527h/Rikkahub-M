package me.rerere.rikkahub.utils

/**
 * RM-005：图片「按显示尺寸解码」的全部计算都在这里。
 *
 * 只有整数运算，不引用 Android 框架类型，所以目标尺寸、采样倍数、上限裁剪
 * 都能用普通 JVM 单测覆盖（见 `ImageDecodeSizingTest`）。
 *
 * 背景：聊天里的图片解码尺寸此前取决于 Coil 从布局约束推出来的请求尺寸。
 * LazyRow / 无界高度等场景下约束里会出现 Infinity，Coil 只能退回原图尺寸，
 * 一张 8000px 长边的照片会在 64dp 的缩略图里解出上百 MB 的位图。这里给每个
 * 显示位算出确切的解码盒，让请求尺寸永远有上限。
 */
object ImageDecodeSizing {
    /** 发送/内联图片沿用的长边上限：超过这个尺寸对接口没有额外价值。 */
    const val MAX_UPLOAD_EDGE: Int = 8000

    /** 屏幕内显示的解码上限：一屏能显示的像素有限，再大只是白占堆。 */
    const val MAX_DISPLAY_EDGE: Int = 2048

    /** 显示盒允许的最大宽高比：超宽全景图按这个比例截断解码宽度。 */
    const val MAX_DISPLAY_ASPECT: Int = 4

    /** 采样倍数的硬上限：2^20，防止异常尺寸把循环拖成死循环。 */
    private const val MAX_SAMPLE_SIZE: Int = 1 shl 20

    /** 解码盒：请求给 Coil 的目标像素尺寸。 */
    data class DecodeBox(val width: Int, val height: Int) {
        val longEdge: Int get() = maxOf(width, height)

        /** RGB_565 位图占用（聊天缩略图按 2 字节/像素估算）。 */
        fun estimatedRgb565Bytes(): Long = width.toLong() * height.toLong() * 2L

        /** ARGB_8888 位图占用（相册保存/导出按 4 字节/像素估算）。 */
        fun estimatedArgb8888Bytes(): Long = width.toLong() * height.toLong() * 4L
    }

    /** 把任意边长裁剪到 [1, maxEdge]：0、负数、超大值都不会传进解码器。 */
    fun boundedEdge(edge: Int, maxEdge: Int = MAX_UPLOAD_EDGE): Int {
        val cap = if (maxEdge > 0) maxEdge else MAX_UPLOAD_EDGE
        return edge.coerceIn(1, cap)
    }

    /**
     * 计算显示位要解码的尺寸。
     *
     * @param fixedHeightPx 布局固定了高度（例如聊天缩略图 72dp）时传像素高度，让高度成为上限；
     *   高度自适应时传 null，宽度上限就是长边上限。
     * @param maxWidthPx 显示位可用的最大宽度（通常是屏幕宽度像素）。
     */
    fun displayBox(
        fixedHeightPx: Int?,
        maxWidthPx: Int,
        maxEdge: Int = MAX_DISPLAY_EDGE,
        maxAspect: Int = MAX_DISPLAY_ASPECT,
    ): DecodeBox {
        val cap = boundedEdge(maxEdge, MAX_DISPLAY_EDGE)
        val aspect = if (maxAspect > 0) maxAspect else MAX_DISPLAY_ASPECT
        val widthCap = boundedEdge(if (maxWidthPx > 0) maxWidthPx else cap, cap)
        if (fixedHeightPx == null) {
            // 高度自适应：宽度按屏幕，高度最多到同一个上限，避免超长竖图解码成细长条
            return DecodeBox(width = widthCap, height = widthCap)
        }
        val height = boundedEdge(fixedHeightPx, cap)
        // 高固定的缩略图里，宽度只需要覆盖「高度 × 最大宽高比」；再宽的图也会被 Fit 缩放
        val width = minOf(widthCap, boundedEdge(height * aspect, cap))
        return DecodeBox(width = width, height = height)
    }

    /**
     * [android.graphics.BitmapFactory.Options.inSampleSize] 的取值：按 2 的幂降采样，
     * 保证降采样后的两边都不小于请求尺寸（即不会比请求更糊），同时尽量少解像素。
     */
    fun inSampleSize(
        sourceWidth: Int,
        sourceHeight: Int,
        targetWidth: Int,
        targetHeight: Int,
    ): Int {
        if (sourceWidth <= 0 || sourceHeight <= 0) return 1
        val targetW = boundedEdge(targetWidth)
        val targetH = boundedEdge(targetHeight)
        var sample = 1
        while (sourceWidth / (sample * 2) >= targetW && sourceHeight / (sample * 2) >= targetH) {
            sample *= 2
        }
        return sample
    }

    /**
     * 只按长边上限降采样：保证降采样后的长边不超过 [maxEdge]。
     * 用于「不能再解出原图」的场景（内联 base64、相册保存前的解码），
     * 与 [inSampleSize] 不同，它允许解出的图比目标略小。
     */
    fun inSampleSizeCapped(
        sourceWidth: Int,
        sourceHeight: Int,
        maxEdge: Int = MAX_UPLOAD_EDGE,
    ): Int {
        if (sourceWidth <= 0 || sourceHeight <= 0) return 1
        val cap = boundedEdge(maxEdge)
        var sample = 1
        while (maxOf(sourceWidth / sample, sourceHeight / sample) > cap && sample < MAX_SAMPLE_SIZE) {
            sample *= 2
        }
        return sample
    }

    /**
     * 长边裁剪后的目标尺寸：把 [width]×[height] 等比缩到长边不超过 [maxEdge]。
     * 已经在上限内时原样返回，不做放大。
     */
    fun clampToLongEdge(width: Int, height: Int, maxEdge: Int = MAX_UPLOAD_EDGE): DecodeBox {
        if (width <= 0 || height <= 0) return DecodeBox(1, 1)
        val cap = boundedEdge(maxEdge)
        val longEdge = maxOf(width, height)
        if (longEdge <= cap) return DecodeBox(width, height)
        val ratio = cap.toDouble() / longEdge.toDouble()
        return DecodeBox(
            width = (width * ratio).toInt().coerceAtLeast(1),
            height = (height * ratio).toInt().coerceAtLeast(1),
        )
    }
}
