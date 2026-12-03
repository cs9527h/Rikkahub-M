package me.rerere.rikkahub.startup

import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AfterFirstContentDrawTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun callbackFollowsContentDrawAndDoesNotUseADetachedView() {
        val drawn = AtomicInteger()
        val drawnAtCallback = AtomicInteger()
        val validCallbacks = AtomicInteger()
        val detachedCallbacks = AtomicInteger()
        val delivered = CountDownLatch(1)

        compose.activityRule.scenario.onActivity { activity ->
            val container = FrameLayout(activity)
            activity.setContentView(container)
            val abandoned = View(activity)
            container.addView(abandoned)
            abandoned.afterFirstContentDraw { detachedCallbacks.incrementAndGet() }
            container.removeView(abandoned)

            val realContent = object : View(activity) {
                override fun onDraw(canvas: Canvas) {
                    super.onDraw(canvas)
                    drawn.incrementAndGet()
                }
            }
            container.addView(realContent)
            realContent.afterFirstContentDraw {
                drawnAtCallback.set(drawn.get())
                validCallbacks.incrementAndGet()
                delivered.countDown()
            }
            assertEquals(0, validCallbacks.get())
        }

        assertTrue(delivered.await(5, TimeUnit.SECONDS))
        assertTrue(drawnAtCallback.get() > 0)
        assertEquals(1, validCallbacks.get())
        assertEquals(0, detachedCallbacks.get())
    }

    @Test fun firstContentDrawSampleUsesDrawTimestampAndIsConsumedOnce() {
        val timing = FirstContentDrawTiming().apply { markApplicationStart(100) }
        val clock = AtomicLong(135)
        val drawnAtCallback = AtomicInteger()
        val contentDrawn = AtomicInteger()
        val sample = AtomicLong(-1)
        val delivered = CountDownLatch(1)

        compose.activityRule.scenario.onActivity { activity ->
            val content = object : View(activity) {
                override fun onDraw(canvas: Canvas) {
                    super.onDraw(canvas)
                    contentDrawn.incrementAndGet()
                    // Simulate different draw and deferred callback timestamps without sleeping.
                    clock.set(150)
                }
            }
            activity.setContentView(content)
            content.afterFirstContentDraw(readDrawUptime = clock::get) { drawnAt ->
                drawnAtCallback.set(contentDrawn.get())
                sample.set(timing.takeSample(drawnAt) ?: -1L)
                delivered.countDown()
            }
            assertEquals(-1L, sample.get())
        }

        assertTrue(delivered.await(5, TimeUnit.SECONDS))
        assertTrue(drawnAtCallback.get() > 0)
        assertEquals(35L, sample.get())
        assertEquals(150L, clock.get())
        assertNull(timing.takeSample(180L))
    }
}
