package me.rerere.rikkahub.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** RM-006：后台命令结束记录的有界淘汰策略。 */
class FinishedTaskRetentionTest {
    private fun task(id: String, endedAt: Long?) = FinishedTaskRetention.RetainedTask(
        id = id,
        finished = endedAt != null,
        endedAt = endedAt,
    )

    @Test
    fun `running tasks are never pruned`() {
        val now = 1_000_000L
        val tasks = listOf(
            FinishedTaskRetention.RetainedTask("running", finished = false, endedAt = null),
            task("old", now - FinishedTaskRetention.FINISHED_TTL_MS - 1),
        )
        val pruned = FinishedTaskRetention.idsToPrune(tasks, now)
        assertEquals(listOf("old"), pruned)
        assertTrue("running" !in pruned)
    }

    @Test
    fun `finished records expire after the ttl`() {
        val now = 5_000_000L
        val fresh = task("fresh", now - 1_000)
        val expired = task("expired", now - FinishedTaskRetention.FINISHED_TTL_MS - 1)
        assertEquals(
            listOf("expired"),
            FinishedTaskRetention.idsToPrune(listOf(fresh, expired), now),
        )
        assertEquals(
            emptyList<String>(),
            FinishedTaskRetention.idsToPrune(listOf(fresh), now),
        )
    }

    @Test
    fun `overflow evicts the oldest finished records first`() {
        val now = 1_000_000L
        val tasks = (1..FinishedTaskRetention.MAX_FINISHED_TASKS + 3).map { index ->
            // 越小的 index 结束得越早
            task("task-$index", now - index * 1_000L)
        } + FinishedTaskRetention.RetainedTask("running", finished = false, endedAt = null)

        val pruned = FinishedTaskRetention.idsToPrune(tasks, now)
        assertEquals(3, pruned.size)
        assertEquals(listOf("task-67", "task-66", "task-65"), pruned)
        assertTrue("running" !in pruned)
        // 淘汰后剩下的正好是上限
        val remaining = tasks.count { it.id !in pruned }
        assertEquals(FinishedTaskRetention.MAX_FINISHED_TASKS + 1, remaining)
    }

    @Test
    fun `pruning is stable when the history is already bounded`() {
        val now = 1_000_000L
        repeat(1_000) {
            val tasks = (1..24).map { index -> task("task-$index", now - index * 1_000L) }
            assertEquals(emptyList<String>(), FinishedTaskRetention.idsToPrune(tasks, now))
        }
    }

    @Test
    fun `empty input needs no eviction`() {
        assertEquals(emptyList<String>(), FinishedTaskRetention.idsToPrune(emptyList(), 0L))
    }
}
