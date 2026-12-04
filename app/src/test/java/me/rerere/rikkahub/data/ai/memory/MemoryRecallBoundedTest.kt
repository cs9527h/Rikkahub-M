package me.rerere.rikkahub.data.repository

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import me.rerere.rikkahub.data.ai.memory.LocalDeterministicEmbeddingProvider
import me.rerere.rikkahub.data.ai.memory.MemoryRecallEngine
import me.rerere.rikkahub.data.ai.memory.MemoryVector
import me.rerere.rikkahub.data.ai.memory.MemoryVectorIndex
import me.rerere.rikkahub.data.ai.memory.MemoryRecallStore
import me.rerere.rikkahub.data.ai.memory.RecallOutcome
import me.rerere.rikkahub.data.ai.memory.RecallResult
import me.rerere.rikkahub.data.ai.memory.buildRecallInjection
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.db.dao.MemoryDAO
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 有界内存检索的回归：分页统计词频 + 有界候选，候选驻留数不随记忆库规模增长。
 * 同时覆盖分页期间的删除、更新、取消，以及诊断决策能否解释一次召回。
 */
class MemoryRecallBoundedTest {

    @Test
    fun pagedRecallUsesCharacterEvidenceForDifferentChineseWordBoundaries() = runTest {
        val dao = FakeMemoryDAO()
        val path = "/topics/equipment.md"
        dao.upsertFiles(listOf(
            MemoryFileEntity(SCOPE, path, "防打滑的球类运动鞋选软底。", 1_700_000_000_000L),
            MemoryFileEntity(SCOPE, "/topics/floor.md", "木地板打蜡后很滑。", 1_700_000_000_000L),
        ))
        val repository = MemoryRepository(dao).apply { embeddingProvider = null }
        val recall = repository.searchRecallWithDiagnostics(SCOPE, "球鞋防滑", limit = 1)
        assertEquals(listOf(path), recall.files.map { it.path })
        assertEquals(7, recall.decisions.single { it.outcome == RecallOutcome.RETURNED }.stage)
        assertTrue(repository.searchRecallWithDiagnostics(SCOPE, "防滑球鞋多少钱？").files.isEmpty())
    }

    @Test
    fun duplicateTitlesDoNotConsumeAResultSlot() = runTest {
        val dao = FakeMemoryDAO()
        dao.upsertFiles(listOf(
            MemoryFileEntity(SCOPE, "/topics/a.md", "---\ntitle: Aurora summit\n---\nFollow the trail.", 1L),
            MemoryFileEntity(SCOPE, "/topics/b.md", "---\ntitle: Aurora summit\n---\nPack water.", 1L),
            MemoryFileEntity(SCOPE, "/topics/c.md", "---\ntitle: Trail conditions\n---\nAurora summit may be muddy.", 1L),
        ))
        val repository = MemoryRepository(dao).apply { embeddingProvider = null }
        val result = repository.searchRecallWithDiagnostics(SCOPE, "Aurora summit", limit = 2)
        assertEquals(listOf("/topics/a.md", "/topics/c.md"), result.files.map { it.path })
    }

    /** 只代理 recallPage，用来数页数并在页间注入并发修改。 */
    private class CountingDao(
        private val inner: MemoryDAO,
        var onPage: suspend (Int) -> Unit = {},
    ) : MemoryDAO by inner {
        var pages = 0
        override suspend fun recallPage(assistantId: String, after: String): List<MemoryFileEntity> {
            pages++
            onPage(pages)
            return inner.recallPage(assistantId, after)
        }
    }

    private fun memory(index: Int, extra: String = ""): MemoryFileEntity {
        val path = "/topics/%05d.md".format(index)
        return MemoryFileEntity(
            assistantId = SCOPE,
            path = path,
            content = """
                ---
                name: topic-$index
                description: 第 $index 条记忆
                aliases: [alpha$index]
                importance: 3
                ---

                - [stated] 第 $index 条记忆记录 alpha 关键词和 beta 细节 $extra
            """.trimIndent(),
            updatedAt = 1_700_000_000_000L + index,
        )
    }

    private suspend fun repository(count: Int): Pair<CountingDao, MemoryRepository> {
        val dao = FakeMemoryDAO()
        dao.upsertFiles((1..count).map { memory(it) })
        val counting = CountingDao(dao)
        return counting to MemoryRepository(counting)
    }

    @Test
    fun candidateResidencyStaysBoundedFor100_1000_10000Memories() = runTest {
        for (count in listOf(100, 1_000, 10_000)) {
            val (dao, repository) = repository(count)
            val started = System.nanoTime()
            val result = repository.searchRecallWithDiagnostics(SCOPE, "alpha 关键词", limit = 5)
            val elapsed = (System.nanoTime() - started) / 1_000_000
            // recallPage 固定 LIMIT 16：整页读满后会再读一次空页确认结束
            val expectedPagesPerPass = count / 16 + 1

            assertEquals("两趟扫描各读一遍", expectedPagesPerPass * 2, result.pagesRead)
            assertEquals(count, result.considered)
            assertTrue(
                "峰值候选应 ≤ limit(5)+弱命中(2)+宽泛兜底(4)，实测 ${result.peakCandidates}",
                result.peakCandidates <= 11,
            )
            assertTrue("返回条数不应超过 limit", result.files.size <= 5)
            assertTrue("决策样本必须有界", result.decisions.size <= 64)
            println("RM-033 bounded n=$count pages=${result.pagesRead} peak=${result.peakCandidates} chars=${result.scannedChars} results=${result.files.size} ${elapsed}ms")
        }
    }

    @Test
    fun broadFallbackRequiresMemoryIntentButShortMatchesStillWork() = runTest {
        val oldImportantPath = "/topics/kiln.md"
        val recentPath = "/topics/cello.md"
        val dao = FakeMemoryDAO()
        dao.upsertFiles(
            listOf(
                MemoryFileEntity(
                    SCOPE, oldImportantPath,
                    "---\ntitle: 制釉\nimportance: 4\n---\n\n陶窑需要分两次烧制。",
                    1_700_000_000_000L,
                ),
                MemoryFileEntity(
                    SCOPE, recentPath,
                    "---\ntitle: Cello\n---\n\n换弦后需要重新调音。",
                    System.currentTimeMillis(),
                ),
            ),
        )
        val repository = MemoryRepository(dao)

        for (query in listOf("", "？", "火星", "galvanometer?", "什么？", "有没有？", "remember galvanometer?")) {
            val result = repository.searchRecallWithDiagnostics(SCOPE, query)
            assertFalse("不应把 $query 当作泛问记忆", result.broad)
            assertTrue("$query 不应召回无关的制釉或大提琴记录", result.files.isEmpty())
        }

        for (query in listOf("你还记得我以前问过什么吗", "以前问过什么？", "What do you remember?")) {
            val recap = repository.searchRecallWithDiagnostics(SCOPE, query)
            assertTrue("$query 应保留泛问记忆", recap.broad)
            assertEquals(setOf(oldImportantPath, recentPath), recap.files.map { it.path }.toSet())
        }

        val pottery = repository.searchRecallWithDiagnostics(SCOPE, "制釉")
        assertFalse(pottery.broad)
        assertEquals(listOf(oldImportantPath), pottery.files.map { it.path })
        val cello = repository.searchRecallWithDiagnostics(SCOPE, "cello?")
        assertFalse(cello.broad)
        assertEquals(listOf(recentPath), cello.files.map { it.path })
    }

    @Test
    fun storagePathsDoNotMatchAutomaticRecallButRemainReadable() = runTest {
        val birdPath = "/topics/avian-index.md"
        val plantPath = "/topics/greenhouse-index.md"
        val dao = FakeMemoryDAO()
        dao.upsertFiles(
            listOf(
                MemoryFileEntity(
                    SCOPE, birdPath,
                    "---\ntitle: 春季观鸟\ndescription: Bird watching notes\naliases: [hirundines]\n---\n\nSwallow migration begins in spring.",
                    1_700_000_000_000L,
                ),
                MemoryFileEntity(
                    SCOPE, plantPath,
                    "---\ntitle: Seedlings\n---\n\nBasil prefers moist soil.",
                    1_700_000_000_001L,
                ),
            ),
        )
        val repository = MemoryRepository(dao)

        for (query in listOf("topics", "avian", "greenhouse", "index", "md", "topics heliotrope")) {
            val recalled = repository.searchRecallWithDiagnostics(SCOPE, query)
            assertTrue("内部路径词不应匹配：$query", recalled.files.isEmpty())
        }
        for (query in listOf("春季观鸟", "watching", "hirundines", "swallow")) {
            assertEquals(listOf(birdPath), repository.searchRecallWithDiagnostics(SCOPE, query).files.map { it.path })
        }
        assertEquals(birdPath, repository.getFile(SCOPE, birdPath)?.path)
        assertEquals(plantPath, repository.getFile(SCOPE, plantPath)?.path)
    }

    @Test
    fun zeroLimitReturnsNothingEvenWhenWeakFallbackExists() = runTest {
        val (_, repository) = repository(20)
        val result = repository.searchRecallWithDiagnostics(SCOPE, "alpha 关键词", limit = 0)
        assertTrue("limit=0 不能因为弱命中兜底又返回两条", result.files.isEmpty())
    }

    @Test
    fun limitOneNeverReturnsTwoWeakMatches() = runTest {
        val dao = FakeMemoryDAO()
        dao.upsertFiles(
            listOf(
                MemoryFileEntity(SCOPE, "/topics/w1.md", "---\nname: w1\n---\n\nalpha 只有一点点相关", 1_700_000_000_000L),
                MemoryFileEntity(SCOPE, "/topics/w2.md", "---\nname: w2\n---\n\nalpha 也只有一点点相关", 1_700_000_000_001L),
            ),
        )
        val result = MemoryRepository(dao).searchRecallWithDiagnostics(SCOPE, "alpha 完全不存在的词组", limit = 1)
        assertTrue("limit=1 最多一条：${result.files.map { it.path }}", result.files.size <= 1)
    }

    @Test
    fun deletingAMemoryBetweenPagesExcludesItFromTheResult() = runTest {
        val dao = FakeMemoryDAO()
        dao.upsertFiles((1..40).map { memory(it) })
        val victim = "/topics/00001.md"
        // 第一页已经读过它，第二页时删除：第二趟不能再把它带回来
        val counting = CountingDao(dao) { page ->
            if (page == 2) dao.markDeleted(SCOPE, victim, 1L)
        }
        val result = MemoryRepository(counting).searchRecallWithDiagnostics(SCOPE, "alpha 关键词")
        assertFalse("分页期间删除的记忆不能出现在结果里", result.files.any { it.path == victim })
    }

    @Test
    fun outdatedMemoryIsFilteredAndExplained() = runTest {
        val dao = FakeMemoryDAO()
        val path = "/topics/outdated.md"
        dao.upsertFiles(
            listOf(
                MemoryFileEntity(
                    SCOPE,
                    path,
                    "---\nname: outdated\ndescription: 旧结论\noutdated: true\nimportance: 3\n---\n\nalpha 关键词 旧结论",
                    1_700_000_000_000L,
                ),
                MemoryFileEntity(SCOPE, "/topics/live.md", "---\nname: live\nimportance: 3\n---\n\nalpha 关键词 新结论", 1_700_000_000_001L),
            ),
        )
        val result = MemoryRepository(dao).searchRecallWithDiagnostics(SCOPE, "alpha 关键词")
        assertFalse("过时记忆不能返回", result.files.any { it.path == path })
        val decision = result.decisions.firstOrNull { it.path == path }
        assertTrue("过滤要有可解释的决策", decision != null && decision.outcome == RecallOutcome.FILTERED_OUTDATED)
        assertEquals("已过时", decision?.reason)
    }

    @Test
    fun cancellingTheCoroutineStopsPaging() = runTest {
        val dao = FakeMemoryDAO()
        dao.upsertFiles((1..200).map { memory(it) })
        val slow = CountingDao(dao) { page -> if (page >= 1) delay(10_000) }
        val repository = MemoryRepository(slow)

        var timedOut = false
        try {
            withTimeout(200) { repository.searchRecallWithDiagnostics(SCOPE, "alpha 关键词") }
        } catch (_: TimeoutCancellationException) {
            timedOut = true
        }
        assertTrue("取消后应立即停止，而不是把整库扫完", timedOut)
    }

    @Test
    fun duplicateTitlesAreCollapsedWithADecision() = runTest {
        val dao = FakeMemoryDAO()
        val body = "---\nname: notes\ntitle: 项目笔记\nimportance: 3\n---\n\nKotlin Compose 项目用 Gradle 构建"
        dao.upsertFiles(
            listOf(
                MemoryFileEntity(SCOPE, "/topics/a.md", body, 1_700_000_000_000L),
                MemoryFileEntity(SCOPE, "/topics/b.md", body, 1_700_000_000_000L),
            ),
        )
        val result = MemoryRepository(dao).searchRecallWithDiagnostics(SCOPE, "Kotlin Compose 项目怎么构建")
        assertEquals("同名记忆只保留一份", 1, result.files.size)
        assertTrue(
            "被折叠的那份要有决策记录",
            result.decisions.any { it.outcome == RecallOutcome.DEDUPED_BY_TITLE },
        )
    }

    @Test
    fun returnedDecisionsCarryReasons() = runTest {
        val (_, repository) = repository(10)
        val result = repository.searchRecallWithDiagnostics(SCOPE, "alpha 关键词")
        assertTrue(result.files.isNotEmpty())
        val returned = result.decisions.filter { it.outcome == RecallOutcome.RETURNED }
        assertEquals(result.files.size, returned.size)
        assertTrue("每条返回都要能说明为什么", returned.all { it.reason.isNotBlank() })
    }

    @Test
    fun repositoryOrderMatchesEngineRankAndInjectedMatches() = runTest {
        val dao = FakeMemoryDAO()
        val files = (1..20).map { memory(it) }
        dao.upsertFiles(files)
        val repository = MemoryRepository(dao)
        // 本条锁「无向量路径」的契约：仓库顺序必须与 rank() 逐条一致。
        // 默认挂载的 LocalDeterministicEmbeddingProvider 属于 RM-038 的混合排序，
        // 会按相似度加减分，顺序有意不同——那部分由 MemoryHybridRecallTest 覆盖。
        repository.embeddingProvider = null
        val assistant = Assistant(name = "bounded", enableMemory = true)
        val scope = assistant.id.toString()
        dao.upsertFiles((1..20).map { memory(it).copy(assistantId = scope) })

        val query = "alpha 关键词 第 3 条"
        val engineOrder = MemoryRecallEngine
            .rank((1..20).map { memory(it).let { e -> me.rerere.rikkahub.data.model.MemoryFile(e.path, e.content, e.updatedAt) } },
                MemoryRecallEngine.analyze(query), limit = 5)
            .map { it.file.path }
        val repositoryOrder = repository.searchRecallWithDiagnostics(scope, query, limit = 5).files.map { it.path }
        assertEquals("仓库路径必须和 rank() 的排序完全一致", engineOrder, repositoryOrder)

        val store = object : MemoryRecallStore {
            override suspend fun search(scope: String, query: String): RecallResult =
                repository.searchRecallWithDiagnostics(scope, query)

            override suspend fun file(scope: String, path: String) =
                repository.getFile(scope, path)
        }
        val injection = buildRecallInjection(assistant, query, hasTools = false, store = store)
        // buildRecallInjection 默认按 10 条检索，这里只比较前 5 条与本轮 limit=5 的结果
        assertEquals("注入清单前 5 条必须就是这轮返回的记忆", repositoryOrder, injection?.matches?.take(5))
        assertTrue("注入清单不应超过默认上限", (injection?.matches?.size ?: 0) <= 10)
    }

    private companion object {
        const val SCOPE = "assistant-bounded"
    }
}
