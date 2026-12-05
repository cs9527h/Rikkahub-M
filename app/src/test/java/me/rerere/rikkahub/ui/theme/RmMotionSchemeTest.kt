package me.rerere.rikkahub.ui.theme

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.material3.MotionScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * RM-011：Material 组件的动效必须来自 [RmMotionTokens]，不能是 Material 自带的那套数值。
 *
 * 这条用例守的是「动效统一」里最容易被糊过去的一环：`MotionScheme.expressive()` 编译得过、
 * 看起来也符合 Expressive，但它和产品自定义的弹簧不是一套，同一次交互里两拨组件速度不同。
 */
class RmMotionSchemeTest {

    private val tokens = RmMotionTokens()
    private val scheme: MotionScheme = RmMotionScheme(tokens)

    private val moduleRoot: File = listOf(
        File("src/main/java/me/rerere/rikkahub"),
        File("app/src/main/java/me/rerere/rikkahub"),
    ).firstOrNull { it.isDirectory }
        ?: error("找不到 app 模块源码目录（当前目录 ${File(".").absolutePath}）")

    @Test
    fun spatialSpecsComeFromTheSpringTokens() {
        val expected = listOf(
            tokens.spatialFast to scheme.fastSpatialSpec<Float>(),
            tokens.spatialDefault to scheme.defaultSpatialSpec<Float>(),
            tokens.spatialSlow to scheme.slowSpatialSpec<Float>(),
        )
        expected.forEach { (token, spec) ->
            assertTrue("空间动效应当是弹簧：$spec", spec is SpringSpec<*>)
            spec as SpringSpec<*>
            assertEquals(token.stiffness.toDouble(), spec.stiffness.toDouble(), 0.001)
            assertEquals(token.dampingRatio.toDouble(), spec.dampingRatio.toDouble(), 0.001)
        }
    }

    @Test
    fun effectSpecsComeFromTheTweenTokens() {
        val expected = listOf(
            tokens.effectsFast to scheme.fastEffectsSpec<Float>(),
            tokens.effectsDefault to scheme.defaultEffectsSpec<Float>(),
            tokens.effectsSlow to scheme.slowEffectsSpec<Float>(),
        )
        expected.forEach { (token, spec) ->
            assertTrue("淡入淡出应当是 tween：$spec", spec is TweenSpec<*>)
            spec as TweenSpec<*>
            assertEquals(token.durationMillis, spec.durationMillis)
        }
    }

    @Test
    fun theSchemeIsNotTheStockExpressiveOne() {
        val stock = MotionScheme.expressive().defaultSpatialSpec<Float>() as SpringSpec<*>
        val ours = scheme.defaultSpatialSpec<Float>() as SpringSpec<*>
        assertTrue(
            "默认空间动效不能还是 Material 自带那套（stock=${stock.stiffness} ours=${ours.stiffness}）",
            kotlin.math.abs(stock.stiffness - ours.stiffness) > 0.001f,
        )
    }

    @Test
    fun themeDoesNotFallBackToTheStockMotionScheme() {
        val theme = File(moduleRoot, "ui/theme/Theme.kt")
        assertTrue("找不到 ${theme.absolutePath}", theme.isFile)
        // 只读代码行：注释里点名的 `MotionScheme.expressive()` 不算违规。
        val code = theme.readLines().joinToString("\n") { it.substringBefore("//") }
        listOf("MotionScheme.expressive(", "MotionScheme.standard(").forEach { call ->
            assertTrue(
                "Theme.kt 又用回了 $call，动效应走 RmMotionScheme(RmTokensShapes.tokens.motion)",
                !code.contains(call),
            )
        }
        assertTrue(
            "Theme.kt 没把 RmMotionScheme 传给 MaterialExpressiveTheme",
            code.contains("motionScheme = motionScheme"),
        )
    }
}
