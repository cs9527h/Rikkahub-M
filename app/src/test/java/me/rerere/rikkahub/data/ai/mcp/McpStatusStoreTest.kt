package me.rerere.rikkahub.data.ai.mcp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlin.uuid.Uuid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpStatusStoreTest {
    @Test fun cancelledRefreshRestoresPriorStatusAndStillCancels() = runBlocking {
        val store = McpStatusStore()
        val server = Uuid.random()
        val entered = CompletableDeferred<Unit>()
        store.update(server, McpStatus.Connected)
        val refresh = launch {
            store.withSyncFeedback(server, isCurrent = { true }) {
                entered.complete(Unit)
                awaitCancellation()
            }
        }
        entered.await()
        assertEquals(McpStatus.Connecting, store.status.value[server])
        refresh.cancel(CancellationException("left settings"))
        refresh.join()
        assertTrue(refresh.isCancelled)
        assertEquals(McpStatus.Connected, store.status.value[server])
    }

    @Test fun cancellationDoesNotClobberNewAuthorizationStatus() = runBlocking {
        val store = McpStatusStore()
        val server = Uuid.random()
        store.update(server, McpStatus.Connected)
        val refresh = launch {
            store.withSyncFeedback(server, isCurrent = { true }) {
                store.update(server, McpStatus.NeedsAuthorization)
                throw CancellationException("late cancellation")
            }
        }
        refresh.join()
        assertTrue(refresh.isCancelled)
        assertEquals(McpStatus.NeedsAuthorization, store.status.value[server])
    }

    @Test fun cancellingDetachedSessionDoesNotRestoreItsStatusOverReplacement() = runBlocking {
        val store = McpStatusStore()
        val server = Uuid.random()
        var current = true
        store.update(server, McpStatus.Connected)
        val refresh = launch {
            store.withSyncFeedback(server, isCurrent = { current }) {
                current = false
                store.remove(server)
                store.update(server, McpStatus.Connecting)
                throw CancellationException("detached")
            }
        }
        refresh.join()
        assertEquals(McpStatus.Connecting, store.status.value[server])
        store.remove(server)
        assertFalse(server in store.status.value)
    }

    @Test fun discardedRefreshRestoresThePreviousStatus() = runBlocking {
        val store = McpStatusStore()
        val server = Uuid.random()
        store.update(server, McpStatus.Connected)
        store.withSyncFeedback(server, isCurrent = { true }) {
            assertEquals(McpStatus.Connecting, store.status.value[server])
        }
        assertEquals(McpStatus.Connected, store.status.value[server])
    }

    @Test fun completedRefreshKeepsItsReportedTerminalStatus() = runBlocking {
        val store = McpStatusStore()
        val server = Uuid.random()
        val failure = McpStatus.Error("synthetic connection failure")
        store.update(server, McpStatus.Connected)
        store.withSyncFeedback(server, isCurrent = { true }) {
            assertEquals(McpStatus.Connecting, store.status.value[server])
            store.update(server, failure)
        }
        assertEquals(failure, store.status.value[server])
    }
}
