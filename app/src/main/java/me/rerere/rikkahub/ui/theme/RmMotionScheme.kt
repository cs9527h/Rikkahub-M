package me.rerere.rikkahub.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.material3.MotionScheme

/**
 * RM-011：把 Material 的动效入口接到项目自己的动效标度上。
 *
 * 之前 [me.rerere.rikkahub.ui.theme.RikkahubTheme] 里写的是
 * `motionScheme = MotionScheme.expressive()`——动效是 Material 自带的那一套，
 * 而 [RmMotionTokens] 只被一处 `animateContentSize` 用到，等于「动效 token 有了但没接线」。
 * 界面里 38 处 `MaterialTheme.motionScheme.*` 因此全部走的是 Material 的默认弹簧，
 * 「统一动效」这一条只能算声明过、没有生效。
 *
 * 这个对象把 [MotionScheme] 的六个入口（三段空间 + 三段效果）全部指向 [RmMotionTokens]：
 * 改 token 就改全站动效，不再需要逐页替换调用点。它没有 `@Composable` 依赖，
 * JVM 单测可以直接断言「scheme 的 spec == token 的 spec」，见 `RmMotionSchemeTest`。
 */
object RmMotionScheme : MotionScheme {
    private val motion: RmMotionTokens = RmTokens().motion

    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = motion.spatialDefault.spec()

    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = motion.spatialFast.spec()

    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = motion.spatialSlow.spec()

    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = motion.effectsDefault.spec()

    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = motion.effectsFast.spec()

    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = motion.effectsSlow.spec()
}
