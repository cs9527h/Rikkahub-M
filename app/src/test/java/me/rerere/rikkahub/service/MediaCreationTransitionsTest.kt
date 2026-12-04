package me.rerere.rikkahub.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

@OptIn(ExperimentalCoroutinesApi::class)
class MediaCreationTransitionsTest {
    private val transitions = MediaCreationTransitions()
    private val recordId = Uuid.random()

    @Test
    fun delayedCancellationKeepsStartupRecoveryFromStartingAReplacement() = runTest {
        var active = true
        val retainedTaskId = "synthetic-tracking-id"
        val stopping = CompletableDeferred<Unit>()
        val releaseRunner = CompletableDeferred<Unit>()
        var resumed = false
        val runner = launch {
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable) {
                    stopping.complete(Unit)
                    releaseRunner.await()
                }
            }
        }
        runCurrent()
        val cancel = launch {
            transitions.serialize(recordId) {
                runner.cancelAndJoin()
                active = false
            }
        }
        stopping.await()
        val restore = launch {
            transitions.resumeActive(recordId, { retainedTaskId.takeIf { active } }) { resumed = true }
        }
        try {
            runCurrent()
            assertFalse(resumed)
            assertFalse(restore.isCompleted)
        } finally {
            releaseRunner.complete(Unit)
        }
        cancel.join()
        restore.join()
        assertFalse(resumed)
    }

    @Test
    fun deletionOwnsTheRecordThroughRunnerAndStorageCleanup() = runTest {
        val otherId = Uuid.random()
        val rows = mutableMapOf(recordId to "remote-tracking-id", otherId to "unrelated-task")
        val stopping = CompletableDeferred<Unit>()
        val releaseRunner = CompletableDeferred<Unit>()
        val deleting = CompletableDeferred<Unit>()
        val releaseStorage = CompletableDeferred<Unit>()
        val appointments = mutableListOf<String>()
        val runners = mutableMapOf<Uuid, Job>(recordId to launch {
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable) {
                    stopping.complete(Unit)
                    releaseRunner.await()
                }
            }
        })
        runCurrent()

        val deletion = launch {
            transitions.deleteAfterStopping(recordId, takeRunner = { runners.remove(recordId) }) {
                deleting.complete(Unit)
                releaseStorage.await()
                rows.remove(recordId)
            }
        }
        stopping.await()
        val retry = launch {
            transitions.serialize(recordId) {
                rows[recordId]?.let { appointments += "retried $it" }
            }
        }
        val startup = launch {
            transitions.resumeActive(recordId, { rows[recordId] }) { appointments += "resumed $it" }
        }
        val unrelated = launch {
            transitions.resumeActive(otherId, { rows[otherId] }) { appointments += "resumed $it" }
        }

        try {
            runCurrent()
            assertTrue(unrelated.isCompleted)
            assertEquals(listOf("resumed unrelated-task"), appointments)
            assertFalse(retry.isCompleted)
            assertFalse(startup.isCompleted)

            releaseRunner.complete(Unit)
            deleting.await()
            runCurrent()
            // Joining the runner is not enough: the record can still be read during storage cleanup.
            assertEquals("remote-tracking-id", rows[recordId])
            assertFalse(retry.isCompleted)
            assertFalse(startup.isCompleted)
        } finally {
            releaseRunner.complete(Unit)
            releaseStorage.complete(Unit)
        }

        deletion.join()
        retry.join()
        startup.join()
        assertFalse(recordId in rows)
        assertFalse(recordId in runners)
        assertEquals(listOf("resumed unrelated-task"), appointments)
    }

    @Test
    fun laterRecoveryUsesCurrentRecordInsteadOfStaleNoTaskSnapshot() = runTest {
        var current: String? = "legacy-active-without-tracking-id"
        val staleEnumeration = checkNotNull(current)
        transitions.serialize(recordId) { current = null } // Cancelled records are now inactive.
        var markedFailed = false
        transitions.resumeActive(recordId, { current }) { markedFailed = true }
        assertEquals("legacy-active-without-tracking-id", staleEnumeration)
        assertFalse(markedFailed)
    }

    @Test
    fun cancelledWaiterDoesNotBlockAnotherRecordOrAFutureTransition() = runTest {
        val release = CompletableDeferred<Unit>()
        val held = launch { transitions.serialize(recordId) { release.await() } }
        runCurrent()
        val waiter = launch { transitions.serialize(recordId) { error("cancelled waiter was admitted") } }
        runCurrent()
        waiter.cancelAndJoin()
        var otherResumed = false
        transitions.resumeActive(Uuid.random(), { Unit }) { otherResumed = true }
        assertTrue(otherResumed)
        release.complete(Unit)
        held.join()
        assertEquals("retry", transitions.serialize(recordId) { "retry" })
    }
}
