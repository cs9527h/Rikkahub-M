package me.rerere.rikkahub.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

/** 形状 token 到 Compose 形状对象的映射，只在这里做一次。 */
fun RmShapeTokens.rounded(cornerDp: Int): RoundedCornerShape = RoundedCornerShape(cornerDp.dp)

fun RmShapeTokens.capsule(): RoundedCornerShape = RoundedCornerShape(percent = capsulePercent)

/** Material 组件形状：把标度里的小/中/大圆角交给所有 Material 组件。 */
fun RmShapeTokens.toMaterialShapes(): Shapes = Shapes(
    extraSmall = rounded(xs),
    small = rounded(sm),
    medium = rounded(md),
    large = rounded(lg),
    extraLarge = rounded(xl),
)

/**
 * 消息气泡形状：大圆角，靠头像一侧的顶角收紧。
 *
 * [pressProgress] 0..1 表示按压进度：按下时四个角一起收向 [RmShapeTokens.bubblePressed]，
 * 这是 M3 Expressive 的「挤压」反馈，用弹簧驱动，不走颜色变化。
 */
fun RmShapeTokens.bubbleShape(isUser: Boolean, pressProgress: Float): RoundedCornerShape {
    val progress = pressProgress.coerceIn(0f, 1f)
    val corner = lerp(bubble.toFloat(), bubblePressed.toFloat(), progress).dp
    val tail = bubbleTail.dp
    return if (isUser) {
        RoundedCornerShape(topStart = corner, topEnd = tail, bottomEnd = corner, bottomStart = corner)
    } else {
        RoundedCornerShape(topStart = tail, topEnd = corner, bottomEnd = corner, bottomStart = corner)
    }
}
