package me.rerere.rikkahub.startup

import java.util.concurrent.atomic.AtomicLong

/** A process can contribute at most its first content draw, never a later activity recreation. */
internal class FirstContentDrawTiming {
    private val startedAt = AtomicLong(UNMARKED)

    fun markApplicationStart(uptimeMillis: Long) {
        if (uptimeMillis >= 0L) startedAt.compareAndSet(UNMARKED, uptimeMillis)
    }

    fun isAwaitingDraw(): Boolean = startedAt.get() >= 0L

    fun takeSample(drawnAtUptimeMillis: Long): Long? {
        val start = startedAt.get()
        if (start < 0L || !startedAt.compareAndSet(start, CONSUMED)) return null

        // Even an invalid/late first draw consumes the mark: a later resize is not a cold start.
        if (drawnAtUptimeMillis <= start) return null
        return (drawnAtUptimeMillis - start).takeIf { it <= MAX_SAMPLE_MILLIS }
    }

    private companion object {
        const val UNMARKED = -1L
        const val CONSUMED = -2L
        const val MAX_SAMPLE_MILLIS = 120_000L
    }
}
