package me.rerere.rikkahub.startup

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StartupMaintenanceGateTest {
    @Test fun headlessStartupKeepsOriginalDelayAndDoesNotRequireAnActivity() = runTest {
        val gate = StartupMaintenanceGate(StandardTestDispatcher(testScheduler), 1_200, 5_000)
        val starts = mutableListOf<Long>()
        launch { gate.awaitStart(); starts += currentTime }
        advanceTimeBy(1_199)
        assertTrue(starts.isEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(1_200L), starts)
        assertFalse(gate.onRouteStarting())
    }

    @Test fun slowInitialRouteDoesNotReleaseUntilActualDrawAndRecreationIsHarmless() = runTest {
        val gate = StartupMaintenanceGate(StandardTestDispatcher(testScheduler), 1_200, 5_000)
        val starts = mutableListOf<Long>()
        launch { gate.awaitStart(); starts += currentTime }
        assertTrue(gate.onRouteStarting())
        advanceTimeBy(2_300)
        runCurrent()
        assertTrue(starts.isEmpty())

        // No draw from the abandoned first route; its replacement supplies the sticky signal.
        assertTrue(gate.onRouteStarting())
        gate.onRouteDrawn()
        gate.onRouteDrawn()
        runCurrent()
        assertEquals(listOf(2_300L), starts)
        assertFalse(gate.onRouteStarting())
    }

    @Test fun earlyDrawStaysStickyButDoesNotStartCleanupBeforeOriginalDelay() = runTest {
        val gate = StartupMaintenanceGate(StandardTestDispatcher(testScheduler), 1_200, 5_000)
        val starts = mutableListOf<Long>()
        launch { gate.awaitStart(); starts += currentTime }
        assertTrue(gate.onRouteStarting())
        advanceTimeBy(200)
        gate.onRouteDrawn()
        advanceTimeBy(999)
        assertTrue(starts.isEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(1_200L), starts)
        assertFalse(gate.onRouteStarting())
    }

    @Test fun noDrawAndBlockedMainRespectTheSameTotalFallback() = runTest {
        val queued = mutableListOf<Runnable>()
        val blockedMain = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                queued += block
            }
        }
        val activeMain = StandardTestDispatcher(testScheduler)
        val starts = mutableListOf<Long>()
        for (main in listOf(activeMain, blockedMain)) {
            val gate = StartupMaintenanceGate(main, 1_200, 5_000)
            assertTrue(gate.onRouteStarting())
            launch { gate.awaitStart(); starts += currentTime }
        }

        advanceTimeBy(4_999)
        assertTrue(starts.isEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(5_000L, 5_000L), starts)
        assertEquals(1, queued.size)
        // The timed-out dispatch can later drain without launching another cleanup.
        queued.single().run()
        runCurrent()
        assertEquals(listOf(5_000L, 5_000L), starts)
    }
}
