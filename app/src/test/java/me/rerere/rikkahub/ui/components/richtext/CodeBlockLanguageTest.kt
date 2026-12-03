package me.rerere.rikkahub.ui.components.richtext

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeBlockLanguageTest {
    @Test
    fun `normalizes case and info string extras`() {
        assertEquals("kotlin", normalizeCodeBlockLanguage("Kotlin"))
        assertEquals("kotlin", normalizeCodeBlockLanguage("  Kotlin title=Main.kt  "))
        assertEquals("kotlin", normalizeCodeBlockLanguage("kotlin\tline-numbers"))
        assertEquals("", normalizeCodeBlockLanguage(null))
        assertEquals("", normalizeCodeBlockLanguage("   "))
    }

    @Test
    fun `maps aliases to canonical display names`() {
        assertEquals("Kotlin", codeBlockLanguage("kt").displayName)
        assertEquals("JavaScript", codeBlockLanguage("js").displayName)
        assertEquals("C++", codeBlockLanguage("c++").displayName)
        assertEquals("YAML", codeBlockLanguage("yml").displayName)
        assertEquals("Shell", codeBlockLanguage("bash").displayName)
        assertEquals("Python", codeBlockLanguage("Python title=app.py").displayName)
    }

    @Test
    fun `plain text languages degrade to the localized label`() {
        listOf(null, "", "   ", "text", "txt", "plain", "plaintext", "plain-text", "none", "-").forEach { raw ->
            val language = codeBlockLanguage(raw)
            assertTrue("expected plain text for '$raw'", language.isPlainText)
            assertNull("no display name for '$raw'", language.displayName)
            assertEquals("plaintext", language.highlightKey)
        }
    }

    @Test
    fun `unknown language keeps the user written label instead of disappearing`() {
        val language = codeBlockLanguage("Brainfuck")
        assertFalse(language.isPlainText)
        assertEquals("Brainfuck", language.displayName)
        assertEquals("brainfuck", language.key)
        assertEquals("brainfuck", language.highlightKey)

        assertEquals("plantuml", codeBlockLanguage("plantuml diagram").displayName)
        assertEquals("plantuml", codeBlockLanguage("PlantUML").displayName.lowercase())
    }

    @Test
    fun `file extensions follow the language with a txt fallback`() {
        assertEquals("kt", codeBlockFileExtension("kotlin"))
        assertEquals("kt", codeBlockFileExtension("Kotlin"))
        assertEquals("py", codeBlockFileExtension("python"))
        assertEquals("yml", codeBlockFileExtension("yaml"))
        assertEquals("sh", codeBlockFileExtension("bash"))
        assertEquals("svg", codeBlockFileExtension("SVG"))
        assertEquals("txt", codeBlockFileExtension(null))
        assertEquals("txt", codeBlockFileExtension("plaintext"))
        assertEquals("txt", codeBlockFileExtension("brainfuck"))
    }

    @Test
    fun `previewable languages survive normalization`() {
        assertTrue(codeBlockLanguage("HTML").key in setOf("html", "svg"))
        assertTrue(codeBlockLanguage("svg extra=1").key == "svg")
        assertFalse(codeBlockLanguage("kotlin").key in setOf("html", "svg"))
    }
}
