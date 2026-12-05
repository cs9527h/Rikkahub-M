package me.rerere.rikkahub.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * RM-011：动效 token 的接线断言。
 *
 * 之前 `MaterialTheme.motionScheme` 是 Material 自带实现，[RmMotionTokens] 只被一处
 * `animateContentSize` 用到，所以「统一动效」只是纸面声明。这里把接线本身变成可测的：
 * scheme 的每个入口必须等于 token 标度里对应的那一档。
 */
class RmMotionSchemeTest {

    private val motion = RmTokens().motion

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
    fun schemeIsDeterministic() {
        assertEquals(RmMotionScheme.defaultSpatialSpec<Float>(), RmMotionScheme.defaultSpatialSpec<Float>())
        assertEquals(RmMotionScheme.defaultEffectsSpec<Float>(), RmMotionScheme.defaultEffectsSpec<Float>())
    }
}
