package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unrelated synthetic volunteer-maintenance notes; both corpora used by earlier reports stay untouched. */
class MemoryRecallLexicalPrecisionTest {
    private val stamp = 1_700_000_000_000L
    private fun file(id: String, title: String, body: String, alias: String? = null) = MemoryFile(
        path = "/topics/$id.md",
        content = "---\ntitle: $title\n" + (alias?.let { "aliases: [$it]\n" } ?: "") + "---\n\n$body",
        updatedAt = stamp,
    )

    @Test fun wholeLexemesRejectAccidentalOverlapsAndKeepParaphraseAnchors() = runBlocking {
        val notes = listOf(
            file("annex", "Cart return", "The wheeled trolley goes behind the annex after unloading."),
            file("studio", "Pink curtain", "Roll up the pink fabric when the rehearsal ends."),
            file("packing", "Badge boxes", "Return spare lanyards to the narrow drawer behind reception."),
            file("garden", "Hydrant cap", "Leave the hydrant wrench on the exterior shelf next to the gate."),
            file("locker", "Locker 142", "The padlock stays on locker 142 during repairs."),
            file("cabinet", "Woodwork labels", "The label for the spare screws lives on the cabinet.", "tag"),
            file("clay", "修理泥坯", "陶土泥坯放在软垫上缓慢阴干。"),
        )
        val positives = listOf(
            "Where should I return the cart?" to "annex",
            "What do we do with the pink curtain afterwards?" to "studio",
            "Where do the spare lanyards go?" to "packing",
            "Which shelf holds our hydrant tool?" to "garden",
            "What do we do with locker 142 during maintenance?" to "locker",
            "Where should a tag be kept?" to "cabinet",
            "泥坯如何慢慢晾干" to "clay",
        )
        val noAnswer = listOf(
            "Art?", "Where do we keep the ink?", "How do I check the age?",
            "Do we own a drone?", "Can you check 42?", "Who is staging?",
        )
        val scope = "synthetic-lexical-precision"
        val dao = FakeMemoryDAO()
        dao.upsertFiles(notes.map { MemoryFileEntity(scope, it.path, it.content, it.updatedAt) })
        val repository = MemoryRepository(dao)
        val misses = positives.mapNotNull { (query, expected) ->
            val ranker = MemoryRecallEngine.rank(notes, MemoryRecallEngine.analyze(query), limit = 5).map { it.file.path }
            val paged = repository.searchRecallWithDiagnostics(scope, query, limit = 5).files.map { it.path }
            println("RM-033 LEXICAL answer query=$query expected=$expected ranker=$ranker paged=$paged")
            query.takeUnless { "/topics/$expected.md" in ranker && "/topics/$expected.md" in paged }
        }
        val leaks = noAnswer.mapNotNull { query ->
            val ranker = MemoryRecallEngine.rank(notes, MemoryRecallEngine.analyze(query), limit = 5).map { it.file.path }
            val paged = repository.searchRecallWithDiagnostics(scope, query, limit = 5).files.map { it.path }
            println("RM-033 LEXICAL no-answer query=$query ranker=$ranker paged=$paged")
            query.takeUnless { ranker.isEmpty() && paged.isEmpty() }
        }
        println("RM-033 LEXICAL Recall@5=${positives.size - misses.size}/${positives.size}; " +
            "no-answer false positives=${leaks.size}/${noAnswer.size}")
        assertEquals("Lost answerable lexical paraphrases", emptyList<String>(), misses)
        assertEquals("Returned accidental substring evidence", emptyList<String>(), leaks)
    }

    @Test fun boundaryPolicyKeepsPunctuationHanAdjacencyAndNumericTokensExplicit() {
        assertTrue("(cart), art-piece".containsRecallLexeme("art"))
        assertTrue("用sqlite迁移旧库".containsRecallLexeme("sqlite"))
        assertTrue("陶土泥坯".containsRecallLexeme("泥坯"))
        assertTrue("rack #42".containsRecallLexeme("42"))
        assertFalse("rack #142".containsRecallLexeme("42"))
        assertFalse("codéart".containsRecallLexeme("art"))
        assertFalse("code\u0301art".containsRecallLexeme("art"))
        assertFalse("cart_art2".containsRecallLexeme("art"))
    }
}
