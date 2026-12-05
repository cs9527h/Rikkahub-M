package me.rerere.rikkahub.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.material3.MotionScheme

/**
 * RM-011：Material 组件的动效曲线也走 [RmMotionTokens]，而不是 Material 自带的那套数值。
 *
 * `MotionScheme.expressive()` 给的是库作者的默认弹簧；产品已经在 [RmMotionTokens] 里定了
 * 三档弹簧与三档淡入淡出（设置页抽屉、列表重排、按压反馈都用它），两套并存的结果是
 * 「同一次交互里，Material 组件和自定义组件弹得不一样快」。这里把 token 直接喂给
 * Material 的 `motionScheme`，让 `animate*AsState`、`AnimatedVisibility` 这类组件默认值
 * 与自定义动画同源。
 *
 * 空间动效（位移/尺寸/布局）用弹簧，纯淡入淡出（透明度/颜色）用 tween —— 与
 * [RmMotionTokens] 的注释口径一致：Expressive 的「物理感」来自弹簧，不是固定时长。
 */
internal class RmMotionScheme(
    private val motion: RmMotionTokens = RmMotionTokens(),
) : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = motion.spatialDefault.spec()

    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = motion.spatialFast.spec()

    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = motion.spatialSlow.spec()

    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = motion.effectsDefault.spec()

    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = motion.effectsFast.spec()

    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = motion.effectsSlow.spec()
}
