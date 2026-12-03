package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MeshGradientVisibilityTest {
    private val motionScale = mutableStateOf(1f)

    @get:Rule
    val compose = createComposeRule(effectContext = object : MotionDurationScale {
        override val scaleFactor: Float get() = motionScale.value
    })

    private val focused = mutableStateOf(true)
    private lateinit var lifecycle: LifecycleRegistry

    private fun showBackground() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val platformWindow = LocalWindowInfo.current
            val window = remember(platformWindow) {
                object : WindowInfo by platformWindow {
                    override val isWindowFocused: Boolean get() = focused.value
                }
            }
            val owner = remember {
                object : LifecycleOwner {
                    override val lifecycle = LifecycleRegistry(this).also {
                        this@MeshGradientVisibilityTest.lifecycle = it
                        it.currentState = Lifecycle.State.RESUMED
                    }
                }
            }
            CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalWindowInfo provides window) {
                Box(Modifier.size(160.dp).testTag("mesh-background")) {
                    MeshGradientBackground()
                }
            }
        }
    }

    private fun colors(): List<Color> {
        val image = compose.onNodeWithTag("mesh-background").captureToImage().toPixelMap()
        return (1..4).flatMap { x -> (1..4).map { y -> image[image.width * x / 5, image.height * y / 8] } }
    }

    @Test
    fun unfocusedAndPausedBackgroundStaysStillAndResumes() {
        showBackground()
        val initial = colors()
        compose.mainClock.advanceTimeBy(650)
        assertNotEquals(initial, colors())

        compose.runOnIdle { focused.value = false }
        compose.mainClock.advanceTimeBy(50)
        val unfocused = colors()
        compose.mainClock.advanceTimeBy(650)
        assertEquals(unfocused, colors())

        compose.runOnIdle {
            focused.value = true
            lifecycle.currentState = Lifecycle.State.STARTED
        }
        compose.mainClock.advanceTimeBy(650)
        assertEquals(unfocused, colors())

        compose.runOnIdle { lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.mainClock.advanceTimeBy(650)
        assertNotEquals(unfocused, colors())
    }

    @Test
    fun zeroAnimationScaleLeavesTheDrawnBackgroundStill() {
        motionScale.value = 0f
        showBackground()
        val still = colors()
        compose.mainClock.advanceTimeBy(650)
        assertEquals(still, colors())

        compose.runOnIdle { motionScale.value = 1f }
        compose.mainClock.advanceTimeBy(650)
        assertNotEquals(still, colors())
    }
}
