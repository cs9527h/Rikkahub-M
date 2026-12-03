package me.rerere.rikkahub.ui.pages.mediacreation

import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

private const val MEDIA_PROGRESS_TICK_MS = 1_000L

internal fun mediaProgressElapsedSeconds(since: Instant, now: Instant): Long =
    Duration.between(since, now).seconds.coerceAtLeast(0)

/** Cold display timer: reads wall time immediately, only while the UI collects it. */
internal fun mediaProgressElapsedTicker(
    since: Instant,
    now: () -> Instant = Instant::now,
): Flow<Long> = flow {
    while (true) {
        emit(mediaProgressElapsedSeconds(since, now()))
        delay(MEDIA_PROGRESS_TICK_MS)
    }
}
