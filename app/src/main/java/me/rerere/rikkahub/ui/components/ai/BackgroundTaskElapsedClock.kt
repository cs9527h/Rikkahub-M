package me.rerere.rikkahub.ui.components.ai

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/** The sheet owns only a display clock, not the background command's lifetime. */
internal suspend fun collectBackgroundTaskElapsedClock(
    runningTaskVisible: Boolean,
    foreground: Flow<Boolean>,
    nowMillis: () -> Long = System::currentTimeMillis,
    onTick: (Long) -> Unit,
) {
    if (!runningTaskVisible) return
    foreground.distinctUntilChanged().collectLatest { visible ->
        if (!visible) return@collectLatest
        // Refresh immediately after resuming instead of showing stale elapsed time.
        onTick(nowMillis())
        while (true) {
            delay(1_000)
            onTick(nowMillis())
        }
    }
}
