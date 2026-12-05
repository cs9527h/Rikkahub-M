package me.rerere.rikkahub.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * RM-011：动效 token 的接线断言。
 *
 * 之前 `MaterialTheme.motionScheme` 是 Material 自带实现，[RmMotionTokens] 只被一处
 * `animateContentSize` 用到，所以「统一动效」只是纸面声明。这里把接线本身变成可测的：
 * scheme 的每个入口必须等于 token 标度里对应的那一档。
 */
class RmMotionSchemeTest {

    private val motion = RmTokens().motion

    private val moduleRoot: File = listOf(
        File("src/main/java/me/rerere/rikkahub"),
        File("app/src/main/java/me/rerere/rikkahub"),
    ).firstOrNull { it.isDirectory }
        ?: error("找不到 app 模块源码目录（当前目录 ${File(".").absolutePath}）")

    @Test
    fun spatialSpecsComeFromTokens() {
        assertEquals(motion.spatialFast.spec<Float>(), RmMotionScheme.fastSpatialSpec<Float>())
        assertEquals(motion.spatialDefault.spec<Float>(), RmMotionScheme.defaultSpatialSpec<Float>())
        assertEquals(motion.spatialSlow.spec<Float>(), RmMotionScheme.slowSpatialSpec<Float>())
    }

    @Test
    fun effectSpecsComeFromTokens() {
        assertEquals(motion.effectsFast.spec<Float>(), RmMotionScheme.fastEffectsSpec<Float>())
        assertEquals(motion.effectsDefault.spec<Float>(), RmMotionScheme.defaultEffectsSpec<Float>())
        assertEquals(motion.effectsSlow.spec<Float>(), RmMotionScheme.slowEffectsSpec<Float>())
    }

    @Test
    fun schemeIsNotTheStockMaterialScheme() {
        // 只要还等于 Material 自带那一套，就说明 token 层没接上（改间距/形状时会各自漂移）。
        assertNotEquals(
            "RmMotionScheme 又退回 Material 自带动效了",
            motion.spatialDefault.spec<Float>(),
            motion.spatialSlow.spec<Float>(),
        )
        assertNotEquals(
            RmMotionScheme.fastSpatialSpec<Float>(),
            RmMotionScheme.slowSpatialSpec<Float>(),
        )
    }

    @Test
    fun themeDoesNotFallBackToTheStockMotionScheme() {
        // 接线本身也要守住：token 类写得再对，Theme.kt 里换回库自带那套就全白接了。
        // 只读代码行——注释里提到 `MotionScheme.expressive()` 是说明文字，不算违规。
        val theme = File(moduleRoot, "ui/theme/Theme.kt")
        assertTrue("找不到 ${theme.absolutePath}", theme.isFile)
        val code = theme.readLines().joinToString("\n") { it.substringBefore("//") }
        listOf("MotionScheme.expressive(", "MotionScheme.standard(").forEach { call ->
            assertTrue(
                "Theme.kt 又用回了 $call，Material 动效应走 RmMotionScheme（RmMotionTokens）",
                !code.contains(call),
            )
        }
        assertTrue(
            "Theme.kt 没把 RmMotionScheme 传给 MaterialExpressiveTheme",
            code.contains("motionScheme = RmMotionScheme"),
        )
    }

    @Test
    fun schemeIsDeterministic() {
        assertEquals(RmMotionScheme.defaultSpatialSpec<Float>(), RmMotionScheme.defaultSpatialSpec<Float>())
        assertEquals(RmMotionScheme.defaultEffectsSpec<Float>(), RmMotionScheme.defaultEffectsSpec<Float>())
    }
}
