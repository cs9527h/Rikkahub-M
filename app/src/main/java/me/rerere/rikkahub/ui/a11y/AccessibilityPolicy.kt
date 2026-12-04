package me.rerere.rikkahub.ui.a11y

import androidx.compose.foundation.layout.sizeIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 无障碍尺寸策略。
 *
 * 这里只放纯函数和常量：Composable 自己读取 [androidx.compose.ui.platform.LocalDensity] 后传进来，
 * 具体数值由 JVM 单测覆盖。这样「触控区域至少 48dp」「200% 字号换行」这类硬要求
 * 不会在下一次改版里被顺手改回去，也不需要在模拟器上才能发现回归。
 */
object AccessibilityPolicy {
    /** WCAG 2.2 目标尺寸与 Material 3 的最小触控目标。 */
    const val MIN_TOUCH_TARGET_DP = 48f

    /**
     * 达到这个字号缩放后，横排的选项按钮组要改成竖排。
     *
     * 横排时每个按钮只有 1/N 的宽度，200% 字号下「跟随系统 / 浅色 / 深色」这类标签
     * 只能靠省略号或缩小字号塞进去，都属于截断。150% 是横排开始明显吃紧的位置。
     */
    const val STACKED_CHOICE_FONT_SCALE = 1.5f

    /** 输入区图标按钮的视觉直径：看着紧凑，但命中区域按 [MIN_TOUCH_TARGET_DP] 补足。 */
    const val COMPACT_ICON_BUTTON_VISUAL_DP = 30f

    /**
     * 视觉尺寸换算出命中区域尺寸。
     *
     * 只会放大，不会缩小：视觉 30dp 的圆形按钮命中区域是 48dp，视觉 56dp 的保持不变。
     * 非法值（NaN / 负数）按最小值处理，避免把触控区域算成 0。
     */
    fun touchTargetDp(visualSizeDp: Float): Float {
        if (visualSizeDp.isNaN()) return MIN_TOUCH_TARGET_DP
        return visualSizeDp.coerceAtLeast(MIN_TOUCH_TARGET_DP)
    }

    /**
     * 命中区域比视觉尺寸多出来的单边留白，用来把视觉元素居中放进更大的命中区域。
     * 视觉尺寸已经够大时返回 0。
     */
    fun touchTargetPaddingDp(visualSizeDp: Float): Float {
        if (visualSizeDp.isNaN()) return 0f
        val target = touchTargetDp(visualSizeDp)
        return ((target - visualSizeDp.coerceAtLeast(0f)) / 2f).coerceAtLeast(0f)
    }

    /**
     * 大字号下单行标题最多给几行。
     *
     * 会话列表和记忆列表的标题原本都是 1 行 + 省略号：200% 字号时一行只放得下十来个汉字，
     * 标题几乎全被截成「今天关于……」。达到 [STACKED_CHOICE_FONT_SCALE] 后放宽到 2~3 行，
     * 默认字号保持原来的单行密度，列表不会被拉长。
     */
    fun titleMaxLines(fontScale: Float, normal: Int = 1, large: Int = 2): Int {
        if (fontScale.isNaN()) return normal
        val lines = if (fontScale >= STACKED_CHOICE_FONT_SCALE) large else normal
        return lines.coerceAtLeast(1)
    }

    /**
     * 横排选项组是否需要改成竖排。
     *
     * 大字号（≥150%）或者选项过多（>4 个）时，横排每个按钮的可用宽度不足以放下完整标签，
     * 竖排后每个按钮占满整行，标签可以保持系统字号不缩小、也不出现省略号。
     */
    fun shouldStackChoiceGroup(fontScale: Float, optionCount: Int): Boolean {
        if (optionCount <= 1) return false
        if (optionCount > 4) return true
        if (fontScale.isNaN()) return false
        return fontScale >= STACKED_CHOICE_FONT_SCALE
    }
}

/**
 * 把命中区域补到至少 48dp，视觉尺寸由调用方自己的 size/内容决定。
 *
 * 用在自绘的 `Box + clickable`、`Surface(onClick)` 这类不是 Material `IconButton` 的控件上，
 * Material 组件本身已经带了最小交互尺寸，不要重复叠加。
 */
fun Modifier.minimumTouchTarget(
    minSizeDp: Float = AccessibilityPolicy.MIN_TOUCH_TARGET_DP,
): Modifier = sizeIn(
    minWidth = minSizeDp.dp,
    minHeight = minSizeDp.dp,
)
