package me.rerere.rikkahub.data.feedback

import org.junit.Assert.assertEquals
import org.junit.Test

class MyFeedbackStoreTest {
    private fun record(id: String, status: String = "open") = MyFeedback(
        publicId = id,
        token = "token-$id",
        category = "bug",
        summary = "摘要 $id",
        createdAt = "2026-12-04T00:00:00+00:00",
        status = status,
    )

    @Test
    fun `new record goes first and replaces the same id`() {
        val existing = listOf(record("A", "open"), record("B", "replied"))
        val updated = MyFeedbackStore.upsert(existing, record("A", "resolved"))

        assertEquals(listOf("A", "B"), updated.map { it.publicId })
        assertEquals("resolved", updated.first().status)
        assertEquals(1, updated.count { it.publicId == "A" })
    }

    @Test
    fun `records are capped so prefs cannot grow forever`() {
        val many = (1..60).map { record("FB-$it") }
        val capped = MyFeedbackStore.upsert(many, record("NEW"))
        assertEquals(50, capped.size)
        assertEquals("NEW", capped.first().publicId)
    }

    @Test
    fun `remove only drops the matching id`() {
        val list = listOf(record("A"), record("B"))
        assertEquals(listOf("B"), MyFeedbackStore.without(list, "A").map { it.publicId })
    }
}
