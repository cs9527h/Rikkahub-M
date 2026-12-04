package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.test.runTest
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.estimateTokenCount
import me.rerere.rikkahub.data.ai.prompts.buildRecallDataPrompt
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.MemoryFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryRecallCandidateBudgetTest {
    private val assistant = Assistant(enableMemory = true, memoryRecallTokenBudget = 500)
    private val impossiblePath = checkNotNull(MemoryFile.normalizePath("/topics/" + "<".repeat(110) + ".md"))

    @Test
    fun rejectsAnOversizedHighRankPathWithoutStarvingTheNextVisibleRecord() = runTest {
        // One body character plus path and instructions is already too large after escaping.
        assertTrue(buildRecallDataPrompt(listOf(RecallExcerpt(impossiblePath, "x")), emptyList(), false).length + 2 > 1_000)
        val rejected = MemoryFile(impossiblePath, "not sent ".repeat(500), 1)
        val viable = MemoryFile("/topics/small.md", "Viable lower-ranked text", 2)
        val injection = checkNotNull(buildRecallInjection(assistant, "fixture", false, store(rejected, viable)))

        val original = listOf(UIMessage.system("stable-prefix"), UIMessage.user("fixture"))
        val outgoing = original.withRecallInjection(injection, original.last().id)

        assertSame(original.first(), outgoing.first())
        assertSame("问题本身不被改写", original.last(), outgoing[1])
        assertEquals(listOf(rejected.path, viable.path), injection.matches)
        assertEquals(listOf(RecallExcerpt(viable.path, viable.content)), injection.excerpts)
        assertEquals(3, outgoing.size)
        assertTrue(outgoing.last().isSynthetic)
        val tail = outgoing.last().parts.last() as UIMessagePart.Text
        assertEquals(injection.prompt, tail.text)
        assertTrue(estimateTokenCount(tail.text) <= 500)
    }

    @Test
    fun onlyAnActuallyIncludedRecordSuppressesAnIdenticalBody() = runTest {
        val text = "Retained synthetic evidence"
        val rejected = MemoryFile(impossiblePath, text, 1)
        val viable = MemoryFile("/topics/reachable.md", text, 2)
        val duplicate = MemoryFile("/topics/duplicate.md", text, 3)
        val injection = checkNotNull(buildRecallInjection(assistant, "fixture", false, store(rejected, viable, duplicate)))

        assertEquals(listOf(RecallExcerpt(viable.path, text)), injection.excerpts)
    }

    @Test
    fun noViableRecordLeavesTheMessageListUnchanged() = runTest {
        val unusable = MemoryFile(impossiblePath, "synthetic", 1)
        val injection = buildRecallInjection(assistant, "fixture", false, store(unusable))
        val original = listOf(UIMessage.system("stable-prefix"), UIMessage.user("fixture"))
        assertNull(injection)
        assertSame(original, original.withRecallInjection(injection))
    }

    private fun store(vararg files: MemoryFile) = object : MemoryRecallStore {
        override suspend fun search(scope: String, query: String) =
            RecallResult(files.toList(), files.size, 0, query, broad = false, filterReasons = emptyMap())

        override suspend fun file(scope: String, path: String): MemoryFile? = null
    }
}
