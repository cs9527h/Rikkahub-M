package me.rerere.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionOrderTest {
    @Test
    fun `numeric segments beat plain string order`() {
        val sorted = sortVersionsByVersion(
            listOf("1.2.8" to 30L, "1.2.18" to 2L, "1.2.9" to 10L)
        )
        assertEquals(listOf("1.2.18", "1.2.9", "1.2.8"), sorted.map { it.first })
    }

    @Test
    fun `count only breaks ties inside the same version`() {
        val sorted = sortVersionsByVersion(
            listOf("1.2.18" to 2L, "1.2.18-debug" to 9L, "1.2.18" to 7L)
        )
        assertEquals("1.2.18-debug", sorted.first().first)
        assertEquals(listOf(7L, 2L), sorted.filter { it.first == "1.2.18" }.map { it.second })
    }

    @Test
    fun `unparseable keys stay at the bottom`() {
        val sorted = sortVersionsByVersion(listOf("unknown" to 100L, "0.9.16" to 1L))
        assertEquals(listOf("0.9.16", "unknown"), sorted.map { it.first })
    }
}
