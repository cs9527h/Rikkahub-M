package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * RM-039：项目级记忆隔离的注入层端到端用例。
 *
 * 仓库级隔离已由 [MemoryScopeIsolationTest] 覆盖；本类走真实注入链路
 * `buildRecallInjection` → 真实 [MemoryRepository]（两趟分页 / 门槛 / 多作用域合并），
 * 从「本轮请求最终看到什么」这一层再钉一遍要求的隔离场景：
 * - 同项目两个助手都能看到项目库，项目外助手看不到；
 * - 未获授权的私有库对其他助手不可见；
 * - 会话库不跨会话泄露；
 * - 显式授权只对被授权助手开放；
 * - 关闭记忆时不检索、不写库，注入结果为 null。
 *
 * 作用域编码复用 [MemoryScopes] 既有前缀，不新增数据库列、不改 schema。
 */
class MemoryProjectScopeE2ETest {

    private val workspaceId = Uuid.random()
    private val aId = Uuid.random()
    private val cId = Uuid.random()
    private val dId = Uuid.random()
    private val grantId = Uuid.random()

    companion object {
        // 会话库作用域在种子与用例之间必须用同一组固定 id，否则随机会话 id 永远召回不到种子记忆。
        private val S1 = Uuid.random()
        private val S2 = Uuid.random()
    }

    private lateinit var repository: MemoryRepository

    private val assistantA = Assistant(name = "A", id = aId, workspaceId = workspaceId, enableMemory = true)
    private val assistantC = Assistant(name = "C", id = cId, workspaceId = workspaceId, enableMemory = true)
    private val assistantD = Assistant(name = "D", id = dId, enableMemory = true)
    private val assistantShared = assistantA.copy(sharedMemoryGrants = listOf(grantId))

    private fun store() = object : MemoryRecallStore {
        override suspend fun search(scope: String, query: String) =
            repository.searchRecallWithDiagnostics(scope, query)

        override suspend fun file(scope: String, path: String) = repository.getFile(scope, path)
    }

    @Before
    fun seed() = runBlocking {
        val dao = FakeMemoryDAO()
        repository = MemoryRepository(dao)
        // 私有库
        write(aId.toString(), "/topics/private-a.md", "我对花生严重过敏，点菜先问清楚")
        write(dId.toString(), "/topics/private-d.md", "我小时候被蜘蛛吓到过")
        // 项目库
        write(MemoryScopes.projectScope(workspaceId), "/topics/project-w.md", "项目约定：提交前先跑单元测试")
        // 会话库
        write(MemoryScopes.sessionScope(S1), "/topics/session-1.md", "这场在聊租房合同的押金条款")
        write(MemoryScopes.sessionScope(S2), "/topics/session-2.md", "另一场在聊菜谱的火候掌握")
        // 显式共享库
        write(MemoryScopes.sharedScope(grantId), "/topics/shared-g.md", "团队值班轮换按周排表")
    }

    private suspend fun write(scope: String, path: String, body: String) {
        repository.writeFile(
            scope, path, "---\ntitle: 记录\n---\n\n- [stated] $body",
            MemoryRepository.NEW_FILE_VERSION,
        )
    }

    @Test
    fun `project library reaches both workspace assistants but stays hidden outside`() = runBlocking {
        val fromA = buildRecallInjection(assistantA, "提交前要做什么", false, store())
        val fromC = buildRecallInjection(assistantC, "项目约定怎么执行", false, store())
        val fromD = buildRecallInjection(assistantD, "提交前要做什么", false, store())

        assertTrue("同项目助手 A 要看到项目库", fromA!!.matches.any { it == "/topics/project-w.md" })
        assertTrue("同项目助手 C 要看到项目库", fromC!!.matches.any { it == "/topics/project-w.md" })
        assertFalse("项目外助手 D 看不到项目库", fromD?.matches?.any { it == "/topics/project-w.md" } == true)
    }

    @Test
    fun `private library never reaches another assistant`() = runBlocking {
        val fromA = buildRecallInjection(assistantA, "花生过敏还能吃什么", false, store())
        val fromD = buildRecallInjection(assistantD, "蜘蛛害怕", false, store())

        assertTrue(fromA!!.matches.any { it == "/topics/private-a.md" })
        assertFalse("D 的召回里不能出现 A 的私有记忆", fromD!!.matches.any { it == "/topics/private-a.md" })
        assertFalse("A 的召回里不能出现 D 的私有记忆", fromA.matches.any { it == "/topics/private-d.md" })
    }

    @Test
    fun `session library does not leak across conversations`() = runBlocking {
        // 两个会话各自的会话库互不可见
        val inS1 = buildRecallInjection(assistantA, "租房合同押金", false, store(), conversationId = S1)
        val inS2 = buildRecallInjection(assistantA, "菜谱火候", false, store(), conversationId = S2)

        assertTrue(inS1!!.matches.any { it == "/topics/session-1.md" })
        assertFalse("S2 会话里不能召回 S1 的会话记忆", inS2!!.matches.any { it == "/topics/session-1.md" })
        assertTrue(inS2.matches.any { it == "/topics/session-2.md" })
    }

    @Test
    fun `shared grant reaches grantee but not ungranted assistant`() = runBlocking {
        val granted = buildRecallInjection(assistantShared, "值班怎么排", false, store())
        val outsider = buildRecallInjection(assistantD, "值班轮换", false, store())

        assertTrue("被授权助手要看到共享库", granted!!.matches.any { it == "/topics/shared-g.md" })
        assertFalse("未授权助手看不到共享库", outsider?.matches?.any { it == "/topics/shared-g.md" } == true)
    }

    @Test
    fun `disabled memory returns null and never touches the store`() = runBlocking {
        val off = assistantA.copy(enableMemory = false)
        var searches = 0
        val countingStore = object : MemoryRecallStore {
            override suspend fun search(scope: String, query: String): RecallResult {
                searches++
                return RecallResult(emptyList(), 0, 0, query, false, emptyMap())
            }

            override suspend fun file(scope: String, path: String) = repository.getFile(scope, path)
        }

        assertNull("关闭记忆时注入结果必须为 null", buildRecallInjection(off, "随便问问", false, countingStore))
        assertTrue("关闭记忆时不能检索记忆库", searches == 0)
    }
}
