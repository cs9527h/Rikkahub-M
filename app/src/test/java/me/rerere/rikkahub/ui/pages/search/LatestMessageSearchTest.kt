package me.rerere.rikkahub.ui.pages.search

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@OptIn(ExperimentalCoroutinesApi::class)
class LatestMessageSearchTest {
    @Test fun supersedingSearchDoesNotWaitForOldReadOrAcceptItsResult() = runTest {
        val updates = mutableListOf<Pair<List<String>, Boolean>>()
        val runner = LatestMessageSearch<String>(this) { items, loading -> updates += items to loading }
        lateinit var oldRead: Continuation<List<String>>
        runner.submit(0) { suspendCoroutine { oldRead = it } }
        runCurrent()

        runner.submit(0) { listOf("new scoped result") }
        runCurrent()
        assertEquals(listOf("new scoped result") to false, updates.last())

        oldRead.resume(listOf("old scoped result"))
        runCurrent()
        assertEquals(listOf("new scoped result") to false, updates.last())
        assertTrue(updates.none { "old scoped result" in it.first })
    }

    @Test fun clearingQueryCancelsDebouncedReplacementAndDiscardsLateOldRead() = runTest {
        val updates = mutableListOf<Pair<List<String>, Boolean>>()
        val runner = LatestMessageSearch<String>(this) { items, loading -> updates += items to loading }
        lateinit var oldRead: Continuation<List<String>>
        runner.submit(0) { suspendCoroutine { oldRead = it } }
        runCurrent()
        runner.submit(300) { error("Cleared debounced query must not reach the database") }
        runCurrent()
        runner.submit(0, null)
        assertEquals(emptyList<String>() to false, updates.last())

        oldRead.resume(listOf("discarded result"))
        advanceTimeBy(301)
        runCurrent()
        assertEquals(emptyList<String>() to false, updates.last())
        assertTrue(updates.none { it.first.isNotEmpty() })
    }

    @Test fun cancelledReadCannotStopLoadingForDebouncedLatestSearch() = runTest {
        val updates = mutableListOf<Pair<List<String>, Boolean>>()
        val runner = LatestMessageSearch<String>(this) { items, loading -> updates += items to loading }
        lateinit var oldRead: Continuation<List<String>>
        runner.submit(0) { suspendCoroutine { oldRead = it } }
        runCurrent()
        runner.submit(300) { listOf("latest result") }
        oldRead.resume(listOf("old result"))
        runCurrent()
        assertEquals(emptyList<String>() to true, updates.last())
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf("latest result") to false, updates.last())
    }
}
