package me.rerere.rikkahub.ui.pages.search

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** The owner submits inputs and publishes results on the same dispatcher (the ViewModel's main thread). */
internal class LatestMessageSearch<T>(
    private val scope: CoroutineScope,
    private val publish: (results: List<T>, loading: Boolean) -> Unit,
) {
    private var revision = 0L
    private var running: Job? = null

    // A null search clears immediately. Never wait for an obsolete SQLite call to finish.
    fun submit(debounceMillis: Long, search: (suspend () -> List<T>)?) {
        val requestedRevision = ++revision
        running?.cancel()
        running = null
        publish(emptyList(), search != null)
        if (search == null) return

        running = scope.launch {
            var completed = false
            try {
                if (debounceMillis > 0) delay(debounceMillis)
                val results = search()
                currentCoroutineContext().ensureActive()
                if (requestedRevision == revision) publish(results, false)
                completed = true
            } finally {
                // An old completion/cancellation must not reset a newer request's loading state.
                if (requestedRevision == revision && !completed) {
                    publish(emptyList(), false)
                }
            }
        }
    }
}
