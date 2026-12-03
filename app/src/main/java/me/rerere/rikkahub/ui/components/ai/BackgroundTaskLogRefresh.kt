package me.rerere.rikkahub.ui.components.ai

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

private const val LOG_POLL_INTERVAL_MS = 1_000L

/** The observer only refreshes the visible log; it never owns the process or the completion events. */
internal suspend fun collectBackgroundTaskLog(
    running: Boolean,
    visible: Flow<Boolean>,
    refresh: suspend () -> Unit,
) {
    visible.distinctUntilChanged().collectLatest { displayed ->
        if (!displayed) return@collectLatest
        // Catch up immediately on return and show the final tail even if the task ended while hidden.
        refresh()
        while (running) {
            delay(LOG_POLL_INTERVAL_MS)
            refresh()
        }
    }
}
