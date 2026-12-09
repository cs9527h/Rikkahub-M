package me.rerere.rikkahub.data.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectTaskBoardTest {
    @Test
    fun `upsert keeps creation time and trims fields`() {
        val first = ProjectTask(id = "t1", title = "  写规格  ", detail = "  details ", createdAt = 10L)
        val board = ProjectTaskBoard().upsert(first, now = 20L)
        assertEquals("写规格", board.tasks.single().title)
        assertEquals("details", board.tasks.single().detail)
        assertEquals(10L, board.tasks.single().createdAt)
        assertEquals(20L, board.tasks.single().updatedAt)

        val edited = board.upsert(first.copy(title = "写验收"), now = 30L)
        assertEquals(10L, edited.tasks.single().createdAt)
        assertEquals(30L, edited.tasks.single().updatedAt)
        assertEquals("写验收", edited.tasks.single().title)
    }

    @Test
    fun `toggle and remove are explicit`() {
        val board = ProjectTaskBoard().upsert(ProjectTask(id = "t1", title = "任务"), now = 1L)
        val done = board.toggle("t1", now = 2L)
        assertEquals(ProjectTaskStatus.DONE, done.tasks.single().status)
        val reopened = done.toggle("t1", now = 3L)
        assertEquals(ProjectTaskStatus.OPEN, reopened.tasks.single().status)
        assertTrue(reopened.remove("t1").tasks.isEmpty())
        assertFalse(reopened.remove("missing").tasks.isEmpty())
    }

    @Test
    fun `json round trip keeps stable ids and no blank tasks`() {
        val board = ProjectTaskBoard(
            tasks = listOf(
                ProjectTask(id = "t1", title = "任务一", detail = "说明", status = ProjectTaskStatus.DONE),
                ProjectTask(id = "t2", title = "   "),
            )
        ).normalized()
        assertEquals(1, board.tasks.size)
        val json = JsonInstant.encodeToString(board)
        val decoded = JsonInstant.decodeFromString<ProjectTaskBoard>(json)
        assertEquals(board, decoded)
    }
}
