package me.rerere.rikkahub.ui.pages.chat

import kotlin.math.PI

/** Accumulates only frame time within a focused, resumed interval. */
internal class MeshGradientClock {
    private var previousFrameNanos: Long? = null
    private var elapsedNanos = 0L

    fun startInterval() {
        previousFrameNanos = null
    }

    fun onFrame(frameNanos: Long, durationScale: Float = 1f): Long {
        val previous = previousFrameNanos
        if (previous == null || frameNanos > previous) {
            if (previous != null) {
                elapsedNanos += ((frameNanos - previous).toDouble() / durationScale).toLong()
            }
            previousFrameNanos = frameNanos
        }
        return elapsedNanos
    }
}

internal fun meshGradientPhase(elapsedNanos: Long, turnMillis: Int, turnsInCycle: Int): Float {
    val turnNanos = turnMillis * 1_000_000L
    // Wide period includes both sin(phase) and cos(phase * 1.15/0.9/1.1).
    // A simple 2π wrap would jump one or more of the vertical trajectories.
    val withinCycle = elapsedNanos % (turnNanos * turnsInCycle)
    return (withinCycle.toDouble() / turnNanos * (2 * PI)).toFloat()
}
