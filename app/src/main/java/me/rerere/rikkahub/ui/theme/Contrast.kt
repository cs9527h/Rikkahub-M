package me.rerere.rikkahub.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.pow

/**
 * WCAG 2.2 对比度计算。
 *
 * 纯 Kotlin，不依赖 Android framework，也不依赖 Compose 渲染：JVM 单测可以直接对
 * 每个预设主题的配色算分，避免「深色模式看起来还行」这类主观判断。
 *
 * 公式见 WCAG 2.2 SC 1.4.3（正文 4.5:1）与 SC 1.4.11（图标/控件 3:1）。
 */
object Contrast {
    /** 正文文本（< 24px 或 < 18.66px 粗体）的最小对比度。 */
    const val TEXT_MIN = 4.5

    /** 大字号文本与图标/控件边框的最小对比度。 */
    const val LARGE_TEXT_MIN = 3.0

    /** 图标、选中态、输入框边框这类非文本信息的最小对比度。 */
    const val UI_COMPONENT_MIN = 3.0

    /**
     * 深色模式下文本选择的底色透明度。
     *
     * Material 3 默认 primary 40%，在深色背景上只有 2.2–2.7:1，选中范围几乎看不出来；
     * 60% 能过 surface / surfaceContainer，但正文实际落在 [surfaceContainerHigh]（聊天气泡）
     * 和 [surfaceContainerLow]（输入框）上，Claude 深色在 60% 只有 2.82:1。
     * 65% 让 7 套预设在这四种内容底上全部 ≥3:1（最差 Claude 3.06:1）。
     */
    const val DARK_TEXT_SELECTION_ALPHA = 0.65f

    /**
     * 单通道 sRGB 值转线性光。
     * 8 位通道除以 255 后按 WCAG 的 0.03928 分段做 gamma 反变换。
     */
    private fun linearize(channel: Double): Double {
        val c = channel.coerceIn(0.0, 1.0)
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    /** 0xRRGGBB / 0xAARRGGBB 里的相对亮度；颜色必须是不透明色，alpha 会被忽略。 */
    fun relativeLuminance(rgb: Int): Double {
        val r = linearize(((rgb shr 16) and 0xFF) / 255.0)
        val g = linearize(((rgb shr 8) and 0xFF) / 255.0)
        val b = linearize((rgb and 0xFF) / 255.0)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    fun relativeLuminance(color: Color): Double =
        relativeLuminance(color.toOpaqueRgb())

    /**
     * 两个不透明颜色的对比度，范围 1.0–21.0。
     * 前景/背景顺序不影响结果（WCAG 用较大亮度除以较小亮度）。
     */
    fun ratio(foregroundRgb: Int, backgroundRgb: Int): Double {
        val a = relativeLuminance(foregroundRgb)
        val b = relativeLuminance(backgroundRgb)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    fun ratio(foreground: Color, background: Color): Double =
        ratio(foreground.toOpaqueRgb(), background.toOpaqueRgb())

    /**
     * 把带透明度的前景压到背景上，返回渲染后的不透明颜色。
     *
     * 用于禁用态（onSurface 38%）、文本选择底色（primary 60%）这类半透明配色：
     * 必须按合成后的颜色算对比度，直接算半透明色会得到没有意义的数值。
     */
    fun overlay(foreground: Color, background: Color, alpha: Float = foreground.alpha): Color {
        val a = alpha.coerceIn(0f, 1f)
        fun mix(f: Float, b: Float): Float = f * a + b * (1f - a)
        return Color(
            red = mix(foreground.red, background.red),
            green = mix(foreground.green, background.green),
            blue = mix(foreground.blue, background.blue),
            alpha = 1f,
        )
    }

    /** 合成后的对比度，等价于 `ratio(overlay(fg, bg, alpha), bg)`。 */
    fun overlayRatio(foreground: Color, background: Color, alpha: Float): Double =
        ratio(overlay(foreground, background, alpha), background)

    private fun Color.toOpaqueRgb(): Int {
        val r = (red.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val g = (green.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val b = (blue.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (r shl 16) or (g shl 8) or b
    }
}
