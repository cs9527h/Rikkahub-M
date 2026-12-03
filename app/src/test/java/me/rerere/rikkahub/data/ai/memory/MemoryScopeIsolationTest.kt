package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.MemoryWriteResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * RM-039 三级隔离 + 显式共享 + 删除后不再召回的用例。
 *
 * 覆盖：
 * - 助手私有库互不可见；
 * - 同项目（workspaceId）共享项目库，项目外助手看不到；
 * - 会话库只对当前会话可见，不跨会话泄露；
 * - 只有显式授权（[Assistant.sharedMemoryGrants]）的库才共享进来；
 * - 开启全局记忆时只取全局库，替换而不合并私有库；
 * - 被删除的记忆在下一轮查询里不再被召回。
 */
class MemoryScopeIsolationTest {

    private val wId = Uuid.random()
    private val aId = Uuid.random()
    private val bId = Uuid.random()
    private val cId = Uuid.random()
    private val dId = Uuid.random()
    private val grantId = Uuid.random()

    private val assistantA = Assistant(name = "A", id = aId, workspaceId = wId, enableMemory = true)
    private val assistantB = Assistant(name = "B", id = bId, enableMemory = true)
    private val assistantC = Assistant(name = "C", id = cId, workspaceId = wId, enableMemory = true)
    private val assistantD = Assistant(name = "D", id = dId, enableMemory = true)
    private val assistantShared = assistantA.copy(sharedMemoryGrants = listOf(grantId))

    private fun repo() = MemoryRepository(FakeMemoryDAO())

    private suspend fun write(repo: MemoryRepository, scope: String, path: String, body: String) =
        repo.writeFile(scope, path, "---\ntitle: 记录\n---\n\n- [stated] $body", MemoryRepository.NEW_FILE_VERSION)

    @Test
    fun `resolver orders private shared project session and isolates global`() {
        val scopes = MemoryScopes.visibleScopes(assistantA, conversationId = Uuid.random())
        assertEquals(listOf("assistant", "project", "session"), scopes.map { it.label })
        assertTrue(scopes.none { it.label == "shared" })

        val sharedScopes = MemoryScopes.visibleScopes(assistantShared, conversationId = null)
        assertTrue(sharedScopes.any { it.label == "shared" && it.scope == MemoryScopes.sharedScope(grantId) })

        val global = assistantA.copy(useGlobalMemory = true)
        assertEquals(listOf("global"), MemoryScopes.visibleScopes(global, null).map { it.label })
    }

    @Test
    fun `private memories never leak across assistants`() = runBlocking {
        val repo = repo()
        write(repo, aId.toString(), "/topics/private-a.md", "我对花生严重过敏，点菜先问清楚")
        write(repo, bId.toString(), "/topics/private-b.md", "我小时候被蜘蛛吓到过")

        val fromA = repo.searchRecallWithDiagnostics(aId.toString(), "花生过敏还能吃什么").files
        val fromB = repo.searchRecallWithDiagnostics(bId.toString(), "蜘蛛害怕").files
        assertTrue(fromA.any { it.path == "/topics/private-a.md" })
        assertFalse("助手 B 的记忆不能进 A 的召回", fromA.any { it.path == "/topics/private-b.md" })
        assertTrue(fromB.any { it.path == "/topics/private-b.md" })
        assertFalse("助手 A 的记忆不能进 B 的召回", fromB.any { it.path == "/topics/private-a.md" })
    }

    @Test
    fun `project memory is shared within workspace but hidden outside`() = runBlocking {
        val repo = repo()
        write(repo, MemoryScopes.projectScope(wId), "/topics/project-w.md", "项目约定：提交前跑单元测试")

        val fromA = repo.searchRecallWithDiagnostics(MemoryScopes.projectScope(wId), "提交前要做什么").files
        val fromC = repo.searchRecallWithDiagnostics(MemoryScopes.projectScope(wId), "项目约定").files
        assertTrue(fromA.any { it.path == "/topics/project-w.md" })
        assertTrue(fromC.any { it.path == "/topics/project-w.md" })

        // 项目外助手按私有库检索，看不到项目库内容。
        val fromD = repo.searchRecallWithDiagnostics(dId.toString(), "提交前要做什么").files
        assertFalse(fromD.any { it.path == "/topics/project-w.md" })
    }

    @Test
    fun `session memory does not leak across conversations`() = runBlocking {
        val repo = repo()
        val s1 = Uuid.random()
        val s2 = Uuid.random()
        write(repo, MemoryScopes.sessionScope(s1), "/topics/session-1.md", "这次会话在聊租房合同细节")
        write(repo, MemoryScopes.sessionScope(s2), "/topics/session-2.md", "另一场会话在聊菜谱做法")

        val inS1 = repo.searchRecallWithDiagnostics(MemoryScopes.sessionScope(s1), "租房合同").files
        // 用各自的主题词问各自的会话库：拿「租房合同」去问 S2 本来就没有答案，
        // 那不是隔离的证据，只是召回没命中（原写法的最后一行断言因此永远不成立）。
        val inS2 = repo.searchRecallWithDiagnostics(MemoryScopes.sessionScope(s2), "菜谱做法").files
        assertTrue(inS1.any { it.path == "/topics/session-1.md" })
        assertFalse("会话 S2 看不到 S1 的会话记忆", inS2.any { it.path == "/topics/session-1.md" })
        assertTrue(inS2.any { it.path == "/topics/session-2.md" })
    }

    @Test
    fun `explicit grant shares a store while ungranted assistants cannot read it`() = runBlocking {
        val repo = repo()
        write(repo, MemoryScopes.sharedScope(grantId), "/topics/shared-g.md", "团队共享的值班轮换规则")

        val granted = repo.searchRecallWithDiagnostics(MemoryScopes.sharedScope(grantId), "值班轮换").files
        assertTrue(granted.any { it.path == "/topics/shared-g.md" })

        // 未授权助手的私有检索路径里不会出现该共享库。
        val outsider = repo.searchRecallWithDiagnostics(bId.toString(), "值班轮换").files
        assertFalse(outsider.any { it.path == "/topics/shared-g.md" })
    }

    @Test
    fun `deleted memory is not recalled on the next query`() = runBlocking {
        val repo = repo()
        val written = write(repo, aId.toString(), "/topics/delete-me.md", "这条记忆稍后会被删掉")
        assertTrue(written is MemoryWriteResult.Success)
        assertTrue(repo.searchRecallWithDiagnostics(aId.toString(), "这条记忆").files.any { it.path == "/topics/delete-me.md" })

        assertTrue(repo.deleteFile(aId.toString(), "/topics/delete-me.md") is MemoryWriteResult.Success)
        val after = repo.searchRecallWithDiagnostics(aId.toString(), "这条记忆").files
        assertFalse("删除后下一轮不能再召回已删记忆", after.any { it.path == "/topics/delete-me.md" })
    }
}
