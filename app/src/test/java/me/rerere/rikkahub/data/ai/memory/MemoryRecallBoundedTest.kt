package me.rerere.rikkahub.data.repository

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import me.rerere.rikkahub.data.ai.memory.RecallOutcome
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
    fun deletingAMemoryBetweenPagesExcludesItAndIsExplained() = runTest {
        val dao = FakeMemoryDAO()
        dao.upsertFiles((1..40).map { memory(it) })
        val victim = "/topics/00001.md"
        val counting = CountingDao(dao) { page ->
            if (page == 1) dao.markDeleted(SCOPE, victim, 1L)
        }
        val result = MemoryRepository(counting).searchRecallWithDiagnostics(SCOPE, "alpha 关键词")
        assertFalse("分页期间删除的记忆不能出现在结果里", result.files.any { it.path == victim })
        val decision = result.decisions.firstOrNull { it.path == victim }
        assertTrue("删除必须有可解释的决策记录", decision != null && decision.outcome == RecallOutcome.FILTERED_DELETED)
        assertEquals("已删除", decision?.reason)
    }

    @Test
    fun updateDuringPagingIsVisibleOnTheNextQuery() = runTest {
        val dao = FakeMemoryDAO()
        dao.upsertFiles((1..40).map { memory(it) })
        val target = "/topics/00001.md"
        val counting = CountingDao(dao) { page ->
            if (page == 1) {
                dao.upsertFile(
                    MemoryFileEntity(
                        SCOPE,
                        target,
                        "---\nname: topic-1\ndescription: 更新后的记忆\naliases: [omega]\nimportance: 3\n---\n\nomega 新内容",
                        1_700_000_000_100L,
                    ),
                )
            }
        }
        MemoryRepository(counting).searchRecallWithDiagnostics(SCOPE, "alpha 关键词")

        val next = MemoryRepository(dao).searchRecallWithDiagnostics(SCOPE, "omega 新内容")
        assertTrue("本轮更新应在下一次查询生效", next.files.any { it.path == target })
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

    private companion object {
        const val SCOPE = "assistant-bounded"
    }
}
