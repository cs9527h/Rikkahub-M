package me.rerere.ai.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ApiKeyInventoryTest {
    @Test
    fun parsesLegacyDelimitersAndDeduplicates() {
        assertEquals(
            listOf("sk-a", "sk-b", "sk-c"),
            ApiKeyInventory.parse("sk-a, sk-b\nsk-c  sk-a"),
        )
        assertEquals("sk-a\nsk-b", ApiKeyInventory.encode(listOf("sk-a", "sk-b", "sk-a")))
    }

    @Test
    fun addRemoveAndMask() {
        assertEquals(listOf("old", "new"), ApiKeyInventory.add("old", "new"))
        assertEquals(listOf("old"), ApiKeyInventory.remove("old\nnew", "new"))
        assertEquals("****", ApiKeyInventory.mask("short"))
        assertEquals("sk-a…-xyz", ApiKeyInventory.mask("sk-abcd-xyz"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsKeyWithWhitespace() {
        ApiKeyInventory.add("", "sk bad")
    }
}
