package me.rerere.rikkahub.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MemoryFileTest {
    private fun file(content: String, path: String = "/topics/food.md") =
        MemoryFile(path = path, content = content, updatedAt = 0)

    private fun MemoryFile.edited(
        title: String = this.title,
        description: String = this.description,
        aliases: List<String> = this.aliases,
        body: String = editableBody,
    ) = file(contentWith(title, description, aliases, body), path)

    @Test
    fun `merged memory keeps ordered unique origins and recall omits provenance`() {
        val first = "<!-- history-source 00000000-0000-0000-0000-0000000000a1 " +
            "00000000-0000-0000-0000-0000000000b1 2026-01-01T00:00:00Z -->"
        val last = "<!-- history-source 00000000-0000-0000-0000-0000000000a2 " +
            "00000000-0000-0000-0000-0000000000b2 2026-02-01T00:00:00Z job-2 -->"
        val original = file("- [stated] Original fact\n\n$first")
        val merged = file(original.appendedHistoryFact("Other fact", last) + "$last\n<!-- history-source bad -->")

        assertEquals(listOf("2026-02-01T00:00:00Z", "2026-01-01T00:00:00Z"), merged.historySources.map { it.time })
        assertEquals(listOf("job-2", null), merged.historySources.map { it.jobId })
        assertEquals(listOf("00000000-0000-0000-0000-0000000000b2", "00000000-0000-0000-0000-0000000000b1"),
            merged.historySources.map { it.messageId.toString() })
        assertEquals("- [stated] Original fact\n\n- [stated] Other fact", merged.recallBody)
    }

    @Test
    fun `composed content uses the layout the memory format describes`() {
        val content = file("").contentWith(
            title = "饮食",
            description = "口味和忌口",
            aliases = listOf("吃的", "food"),
            body = "- [stated] 不吃香菜",
        )

        assertEquals(
            """
            ---
            name: food
            title: 饮食
            description: 口味和忌口
            aliases: [吃的, food]
            ---

            - [stated] 不吃香菜

            """.trimIndent(),
            content,
        )
    }

    @Test
    fun `values that are not plain yaml scalars survive a round trip`() {
        val description = "Covers: food, #tags and \"quotes\" - " + "a long sentence ".repeat(12).trim()
        val edited = file("").edited(
            title = "2024",
            description = description,
            aliases = listOf("a, b", "[x]", "yes"),
            body = "body",
        )

        assertEquals("2024", edited.title)
        assertEquals(description, edited.description)
        assertEquals(listOf("a, b", "[x]", "yes"), edited.aliases)
        assertEquals("body\n", edited.body)
    }

    @Test
    fun `line breaks in title and description are collapsed`() {
        val edited = file("").edited(title = " 饮食\n", description = "第一行\n  第二行")

        assertEquals("饮食", edited.title)
        assertEquals("第一行 第二行", edited.description)
    }

    @Test
    fun `empty fields are left out and name follows the path`() {
        val content = file("---\nname: wrong\ntitle: Old\ndescription: old\naliases: [a]\n---\n\nbody\n")
            .contentWith(title = "", description = " ", aliases = emptyList(), body = "body")

        assertEquals("---\nname: food\n---\n\nbody\n", content)
    }

    @Test
    fun `keys without an input field are kept`() {
        val edited = file("---\nname: food\ntitle: Food\nsource: import\n---\n\nbody\n").edited(title = "饮食")

        assertEquals("---\nname: food\ntitle: 饮食\nsource: import\n---\n\nbody\n", edited.content)
    }

    @Test
    fun `saving without changes keeps a well formed file as it is`() {
        val original = file("---\nname: food\ntitle: 饮食\ndescription: 口味\naliases: [吃的]\n---\n\n- [stated] 不吃香菜\n")

        assertEquals(original.content, original.edited().content)
    }

    @Test
    fun `unreadable frontmatter stays visible in the body`() {
        val broken = "---\nname: food\ndescription: Food: likes spicy\n---\n\n- [stated] 不吃香菜\n"
        val original = file(broken)

        assertEquals(broken, original.editableBody)
        val edited = original.edited(description = "口味")
        assertEquals("口味", edited.description)
        assertEquals(broken, edited.body)
    }

    @Test
    fun `aliases containing a comma stay whole when another one is added`() {
        val original = file("---\nname: food\naliases: ['a, b', 吃的，喝的]\n---\n\nbody\n")
        assertEquals(listOf("a, b", "吃的，喝的"), original.aliases)

        assertEquals(listOf("a, b", "吃的，喝的", "c"), original.edited(aliases = original.aliases + "c").aliases)
    }

    // RM-037：过期只提示、不自动停召回；确认后从当天重新计时。
    private fun confirmed(content: String, updatedAt: Long = 0) =
        MemoryFile(path = "/topics/food.md", content = content, updatedAt = updatedAt)

    @Test
    fun `confirmed date in frontmatter resets the reconfirm clock`() {
        val file = confirmed(
            """
            ---
            name: food
            confirmed: 2026-12-03
            ---

            - [stated] 不吃香菜
            """.trimIndent()
        )

        assertEquals(LocalDate.of(2026, 12, 3), file.confirmedAt)
        assertFalse(file.needsReconfirmation(LocalDate.of(2027, 5, 31)))
        assertTrue(file.needsReconfirmation(LocalDate.of(2027, 6, 1)))
    }

    @Test
    fun `file without explicit confirmation counts from its last update`() {
        val day = LocalDate.of(2026, 1, 1)
        val updatedAt = day.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val file = confirmed("---\nname: food\n---\n\n- [stated] 不吃香菜\n", updatedAt = updatedAt)

        assertNull(file.confirmedAt)
        assertEquals(day, file.lastConfirmedDate)
        assertFalse(file.needsReconfirmation(LocalDate.of(2026, 6, 29)))
        assertTrue(file.needsReconfirmation(LocalDate.of(2026, 6, 30)))
    }

    @Test
    fun `outdated and deleted memories never ask for reconfirmation`() {
        val old = confirmed("---\nname: food\nconfirmed: 2020-01-01\n---\n\n- [stated] 不吃香菜\n")
        assertTrue(old.needsReconfirmation(LocalDate.of(2026, 12, 3)))

        val outdated = confirmed(old.contentWithOutdated(true))
        assertFalse(outdated.needsReconfirmation(LocalDate.of(2026, 12, 3)))

        val deleted = old.copy(deletedAt = 1L)
        assertFalse(deleted.needsReconfirmation(LocalDate.of(2026, 12, 3)))
    }

    @Test
    fun `an unreadable confirmed value is ignored instead of breaking the file`() {
        val file = confirmed("---\nname: food\nconfirmed: 昨天\n---\n\n- [stated] 不吃香菜\n")

        assertNull(file.confirmedAt)
        assertEquals("- [stated] 不吃香菜", file.recallBody.trim())
    }

    @Test
    fun `confirming keeps titles aliases body and other frontmatter keys`() {
        val original = confirmed(
            """
            ---
            name: food
            title: 饮食
            description: 口味和忌口
            aliases: [吃的, food]
            importance: 3
            ---

            - [stated] 不吃香菜
            """.trimIndent()
        )
        val confirmedFile = confirmed(original.contentWithConfirmed(LocalDate.of(2026, 12, 3)))

        assertEquals(LocalDate.of(2026, 12, 3), confirmedFile.confirmedAt)
        assertEquals("饮食", confirmedFile.title)
        assertEquals("口味和忌口", confirmedFile.description)
        assertEquals(listOf("吃的", "food"), confirmedFile.aliases)
        assertEquals("- [stated] 不吃香菜", confirmedFile.recallBody.trim())
        // 内容变了版本必须变，否则乐观锁会让另一处写入被误判为无冲突
        assertTrue(original.version != confirmedFile.version)
        assertFalse(confirmedFile.needsReconfirmation(LocalDate.of(2027, 1, 1)))
    }
}
