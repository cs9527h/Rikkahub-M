package me.rerere.rikkahub.startup

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Delays only the app's cleanup queue when an initial content draw is known to be pending. */
internal class StartupMaintenanceGate(
    private val mainDispatcher: CoroutineDispatcher,
    private val minimumDelayMillis: Long,
    private val fallbackMillis: Long,
) {
    private val firstDraw = CompletableDeferred<Unit>()
    private var routeStarting = false // Main thread only.
    @Volatile private var opened = false

    init {
        require(minimumDelayMillis >= 0 && fallbackMillis > minimumDelayMillis)
    }

    fun onRouteStarting(): Boolean {
        if (opened || firstDraw.isCompleted) return false
        routeStarting = true
        return true
    }

    fun onRouteDrawn() {
        firstDraw.complete(Unit)
    }

    suspend fun awaitStart() {
        withTimeoutOrNull(fallbackMillis) {
            delay(minimumDelayMillis)
            // Inspect activity startup on Main: Application.onCreate and the activity callbacks
            // also run there. Checking an IO snapshot could race a slow UI startup.
            if (readRouteStartingOnMain()) firstDraw.await()
        }
        opened = true
    }

    // Unlike a structured withContext(Main) child, this callback cannot hold the timeout
    // open while Main is unable to drain its queue.
    private suspend fun readRouteStartingOnMain(): Boolean = suspendCancellableCoroutine { continuation ->
        mainDispatcher.dispatch(continuation.context) {
            if (continuation.isActive) continuation.resume(routeStarting)
        }
    }
}
