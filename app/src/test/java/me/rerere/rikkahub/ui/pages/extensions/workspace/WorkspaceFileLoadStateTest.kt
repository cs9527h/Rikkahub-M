package me.rerere.rikkahub.ui.pages.extensions.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceFileLoadStateTest {
    @Test
    fun recoverableReadFailureCanRetryAndFinish() {
        val initial = WorkspaceFileLoadState()
        assertEquals(initial, initial.retry())
        val failed = initial.finished(0, "temporary read error")
        assertFalse(failed.loading)
        assertEquals("temporary read error", failed.error)

        val retrying = failed.retry()
        assertEquals(1, retrying.attempt)
        assertTrue(retrying.loading)
        assertNull(retrying.error)
        assertEquals(retrying, retrying.finished(0, "stale response"))
        assertEquals(retrying, retrying.finished(0, null))

        val recovered = retrying.finished(1, null)
        assertFalse(recovered.loading)
        assertNull(recovered.error)
        assertEquals(recovered, recovered.retry())
        assertEquals(recovered, recovered.finished(1, "late duplicate"))
    }

    @Test
    fun anotherFailureAfterRetryIsVisibleAndCanRetryAgain() {
        val first = WorkspaceFileLoadState().finished(0, "first").retry()
        val second = first.finished(1, "second")
        assertEquals("second", second.error)
        assertFalse(second.loading)
        val next = second.retry()
        assertEquals(2, next.attempt)
        assertTrue(next.loading)
        assertNull(next.error)
    }
}
