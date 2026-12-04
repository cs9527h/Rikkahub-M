package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.memoryId
import me.rerere.rikkahub.data.repository.projectMemoryUnavailable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * RM-039 项目级独立记忆：写入路径必须和召回路径使用同一个作用域。
 *
 * 之前的实现只在召回层按 `workspaceId` 展开项目库，工具写入和后台整理仍然写 `assistant.id`，
 * 于是「项目库」只读不写，实际仍是助手级隔离。这里锁住写入口：
 * - 开启项目记忆且绑定工作区时，读写的都是 `project:<workspaceId>`；
 * - 同工作区的其他助手读到同一份内容，工作区外不可见；
 * - 未绑定工作区或关闭开关时回退助手私有库，不凭空创建项目；
 * - 全局记忆优先级最高，开启后不再写项目库。
 */
class ProjectMemoryWriteTest {

    private val workspace = Uuid.random()
    private val otherWorkspace = Uuid.random()
    private val assistantId = Uuid.random()
    private val teammateId = Uuid.random()
    private val outsiderId = Uuid.random()

    private val projectAssistant = Assistant(
        name = "项目助手",
        id = assistantId,
        workspaceId = workspace,
        enableMemory = true,
        writeToProjectMemory = true,
    )
    private val teammate = Assistant(
        name = "同项目助手",
        id = teammateId,
        workspaceId = workspace,
        enableMemory = true,
    )
    private val outsider = Assistant(
        name = "项目外助手",
        id = outsiderId,
        workspaceId = otherWorkspace,
        enableMemory = true,
    )

    private fun repo() = MemoryRepository(FakeMemoryDAO())

    @Test
    fun `project switch resolves memory id to workspace scope`() {
        assertEquals(MemoryScopes.projectScope(workspace), projectAssistant.memoryId)
        assertEquals(teammateId.toString(), teammate.memoryId)
        assertEquals(MemoryScopes.projectScope(workspace), teammate.copy(writeToProjectMemory = true).memoryId)
    }

    @Test
    fun `project switch without workspace refuses to fall back to assistant memory`() {
        val noWorkspace = projectAssistant.copy(workspaceId = null)
        assertEquals(MemoryScopes.UNAVAILABLE_PROJECT_SCOPE, noWorkspace.memoryId)
        assertTrue("项目模式没有项目时不能展开私有库", MemoryScopes.visibleScopes(noWorkspace).isEmpty())
        assertTrue(noWorkspace.projectMemoryUnavailable)
    }

    @Test
    fun `global memory wins over project switch`() {
        val global = projectAssistant.copy(useGlobalMemory = true)
        assertEquals(MemoryRepository.GLOBAL_MEMORY_ID, global.memoryId)
        assertEquals(listOf("global"), MemoryScopes.visibleScopes(global).map { it.label })
    }

    @Test
    fun `project mode does not read the assistant private store`() {
        val scopes = MemoryScopes.visibleScopes(projectAssistant, conversationId = Uuid.random())
        assertEquals(listOf("project", "session"), scopes.map { it.label })
        assertEquals(MemoryScopes.projectScope(workspace), scopes.first().scope)

        val granted = projectAssistant.copy(sharedMemoryGrants = listOf(Uuid.random()))
        assertEquals(
            listOf("project", "shared", "session"),
            MemoryScopes.visibleScopes(granted, Uuid.random()).map { it.label }
        )
    }

    @Test
    fun `write goes to project store and teammate reads it`() = runBlocking {
        val repo = repo()
        val written = repo.writeFile(
            projectAssistant.memoryId,
            "/topics/project-release.md",
            "---\ntitle: 发布约定\n---\n\n- [stated] 发布前必须检查签名和双 ABI",
            MemoryRepository.NEW_FILE_VERSION,
        )
        assertTrue(written is me.rerere.rikkahub.data.repository.MemoryWriteResult.Success)

        val teammateHit = repo.searchRecallWithDiagnostics(
            MemoryScopes.projectScope(workspace),
            "发布前要检查什么",
        ).files
        assertTrue("同工作区的助手必须能读到项目记忆", teammateHit.any { it.path == "/topics/project-release.md" })

        val outsiderHit = repo.searchRecallWithDiagnostics(
            MemoryScopes.projectScope(otherWorkspace),
            "发布前要检查什么",
        ).files
        assertFalse("工作区外不能读到项目记忆", outsiderHit.any { it.path == "/topics/project-release.md" })
    }

    @Test
    fun `project write does not leak into assistant private store`() = runBlocking {
        val repo = repo()
        repo.writeFile(
            projectAssistant.memoryId,
            "/topics/project-only.md",
            "---\ntitle: 项目约定\n---\n\n- [stated] 项目内共享部署口令轮换规则",
            MemoryRepository.NEW_FILE_VERSION,
        )

        val privateHit = repo.searchRecallWithDiagnostics(assistantId.toString(), "部署口令轮换").files
        assertFalse("开启项目记忆后不应再写助手私有库", privateHit.any { it.path == "/topics/project-only.md" })
        val projectHit = repo.searchRecallWithDiagnostics(MemoryScopes.projectScope(workspace), "部署口令轮换").files
        assertTrue(projectHit.any { it.path == "/topics/project-only.md" })
    }

    @Test
    fun `explicit scope grant reads another assistant store without copying it`() = runBlocking {
        val repo = repo()
        repo.writeFile(
            teammateId.toString(),
            "/topics/teammate-secret.md",
            "---\ntitle: 客户偏好\n---\n\n- [stated] 客户只接受周五下午回访",
            MemoryRepository.NEW_FILE_VERSION,
        )

        val granted = projectAssistant.copy(sharedMemoryScopeIds = listOf(teammateId.toString()))
        val scopes = MemoryScopes.visibleScopes(granted, conversationId = null)
        assertEquals(listOf("project", "shared"), scopes.map { it.label })
        assertEquals(teammateId.toString(), scopes[1].scope)
        val hit = repo.searchRecallWithDiagnostics(teammateId.toString(), "客户什么时候回访").files
        assertTrue(hit.any { it.path == "/topics/teammate-secret.md" })

        val ungranted = projectAssistant
        val ungrantedScopes = MemoryScopes.visibleScopes(ungranted, conversationId = null)
        assertFalse("未授权时不能出现对方的记忆库", ungrantedScopes.any { it.scope == teammateId.toString() })
    }

    @Test
    fun `private assistant can be granted read access to a project store`() = runBlocking {
        val repo = repo()
        repo.writeFile(
            MemoryScopes.projectScope(workspace),
            "/topics/project-grant.md",
            "---\ntitle: 项目排期\n---\n\n- [stated] 里程碑评审排在每月最后一个周四",
            MemoryRepository.NEW_FILE_VERSION,
        )

        val grantedTeammate = teammate.copy(sharedMemoryScopeIds = listOf(MemoryScopes.projectScope(workspace)))
        val scopes = MemoryScopes.visibleScopes(grantedTeammate, conversationId = null)
        assertEquals(listOf("assistant", "shared"), scopes.map { it.label })
        // 授权库与本工作区项目库是同一作用域，只保留一次，避免重复扫描。
        assertEquals(listOf(teammateId.toString(), MemoryScopes.projectScope(workspace)), scopes.map { it.scope })
    }
}
