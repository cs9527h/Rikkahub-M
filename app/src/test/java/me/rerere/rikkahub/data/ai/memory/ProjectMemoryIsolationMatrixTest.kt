package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.memoryId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * RM-039 项目级记忆的隔离矩阵（注入链路，不依赖 Room）。
 *
 * 每个用例都从「本轮实际可见的作用域」出发，而不是只调一个字符串工具函数：
 * - 同项目不同会话共享；
 * - 不同项目严格隔离；
 * - 同一助手服务多个项目时不串库；
 * - 项目不可用/删除时不回退私有库；
 * - 关闭记忆时一次检索都不发生；
 * - 会话分叉复制会话库，之后互不覆盖。
 */
class ProjectMemoryIsolationMatrixTest {

    private val projectA = Uuid.random()
    private val projectB = Uuid.random()
    private val assistantId = Uuid.random()
    private val conversationA1 = Uuid.random()
    private val conversationA2 = Uuid.random()
    private val conversationB = Uuid.random()

    private lateinit var repository: MemoryRepository

    private fun newRepository() = MemoryRepository(FakeMemoryDAO()).also { repository = it }

    private fun store(searches: MutableList<String>? = null) = object : MemoryRecallStore {
        override suspend fun search(scope: String, query: String): RecallResult {
            searches?.add(scope)
            return repository.searchRecallWithDiagnostics(scope, query)
        }

        override suspend fun file(scope: String, path: String): me.rerere.rikkahub.data.model.MemoryFile? =
            repository.getFile(scope, path)
    }

    private suspend fun write(scope: String, path: String, body: String) {
        repository.writeFile(
            scope,
            path,
            "---\ntitle: 记录\n---\n\n- [stated] $body",
            MemoryRepository.NEW_FILE_VERSION,
        )
    }

    private fun projectAssistant(project: Uuid = projectA) = Assistant(
        name = "项目助手",
        id = assistantId,
        workspaceId = project,
        enableMemory = true,
        writeToProjectMemory = true,
    )

    @Test
    fun `two sessions of the same project share project memory`() = runBlocking {
        newRepository()
        write(MemoryScopes.projectScope(projectA), "/topics/shared.md", "项目部署窗口固定在周四晚")
        val assistant = projectAssistant()

        val first = buildRecallInjection(
            assistant,
            "部署窗口",
            false,
            store(),
            conversationId = conversationA1,
        )
        val second = buildRecallInjection(
            assistant,
            "部署窗口",
            false,
            store(),
            conversationId = conversationA2,
        )

        assertTrue(first!!.matches.any { it == "/topics/shared.md" })
        assertTrue(second!!.matches.any { it == "/topics/shared.md" })
        assertEquals(MemoryScopes.projectScope(projectA), first.scope)
        assertEquals(MemoryScopes.projectScope(projectA), second.scope)
    }

    @Test
    fun `different projects never see each other`() = runBlocking {
        newRepository()
        write(MemoryScopes.projectScope(projectA), "/topics/a.md", "A 项目使用蓝色发布通道")
        write(MemoryScopes.projectScope(projectB), "/topics/b.md", "B 项目使用绿色发布通道")

        val inA = buildRecallInjection(
            projectAssistant(projectA),
            "发布通道",
            false,
            store(),
            conversationId = conversationA1,
        )
        val inB = buildRecallInjection(
            projectAssistant(projectB),
            "发布通道",
            false,
            store(),
            conversationId = conversationB,
        )

        assertTrue(inA!!.matches.any { it == "/topics/a.md" })
        assertFalse(inA.matches.any { it == "/topics/b.md" })
        assertTrue(inB!!.matches.any { it == "/topics/b.md" })
        assertFalse(inB.matches.any { it == "/topics/a.md" })
    }

    @Test
    fun `same assistant serving two projects cannot cross use memory`() = runBlocking {
        newRepository()
        write(MemoryScopes.projectScope(projectA), "/topics/a.md", "A 项目灰度比例是百分之五")
        write(MemoryScopes.projectScope(projectB), "/topics/b.md", "B 项目灰度比例是百分之五十")
        write(assistantId.toString(), "/topics/private.md", "助手私有备注：周五不要发版")

        // 同一 assistant.id，只把会话固定的项目换成 A/B；这就是「一个助手服务多个项目」。
        val scopedToA = projectAssistant(projectA)
        val scopedToB = projectAssistant(projectB)
        val requestA = buildRecallInjection(scopedToA, "灰度比例", false, store(), conversationId = conversationA1)
        val requestB = buildRecallInjection(scopedToB, "灰度比例", false, store(), conversationId = conversationB)

        assertTrue(requestA!!.matches.any { it == "/topics/a.md" })
        assertFalse(requestA.matches.any { it == "/topics/b.md" })
        assertFalse(requestA.matches.any { it == "/topics/private.md" })
        assertTrue(requestB!!.matches.any { it == "/topics/b.md" })
        assertFalse(requestB.matches.any { it == "/topics/a.md" })
        assertFalse(requestB.matches.any { it == "/topics/private.md" })
    }

    @Test
    fun `project mode with deleted project returns no memory and no fallback`() = runBlocking {
        newRepository()
        write(assistantId.toString(), "/topics/private.md", "助手私有备注：周五不要发版")
        write(MemoryScopes.projectScope(projectA), "/topics/a.md", "A 项目发布通道")

        val searches = mutableListOf<String>()
        val assistant = projectAssistant(projectA)
        val deleted = buildRecallInjection(
            assistant = assistant,
            query = "发布通道",
            hasTools = false,
            store = store(searches),
            conversationId = conversationA1,
            projectAvailable = false,
        )

        assertNull("项目删除后不能注入任何记忆", deleted)
        assertTrue("项目删除后必须一次都不检索", searches.isEmpty())
        assertTrue(MemoryScopes.visibleScopes(assistant, conversationA1, projectAvailable = false).isEmpty())
        assertEquals(
            MemoryScopes.UNAVAILABLE_PROJECT_SCOPE,
            assistant.copy(workspaceId = null).memoryId,
        )
    }

    @Test
    fun `assistant mode keeps its private library first and reads the project read-only`() {
        // RM-039 原文：项目模式召回只读项目库；助手模式仍读私有库，并可选读同工作区项目库。
        // 这条把「助手模式」那一半钉住：本助手自己的库可写，同工作区项目库只读补充。
        val assistant = projectAssistant(projectA).copy(writeToProjectMemory = false)
        val scopes = MemoryScopes.visibleScopes(assistant, conversationA1)

        assertEquals(
            listOf(
                assistantId.toString(),
                MemoryScopes.projectScope(projectA),
                MemoryScopes.sessionScope(conversationA1)
            ),
            scopes.map { it.scope },
        )
        assertEquals(listOf("assistant", "project", "session"), scopes.map { it.label })
        assertTrue("助手模式下只有私有库可写", scopes.single { it.writable }.scope == assistantId.toString())
        assertEquals(MemoryScopes.writeScope(assistant, conversationA1), assistantId.toString())
        assertEquals(assistantId.toString(), assistant.memoryId)
    }

    @Test
    fun `disabled memory never searches even when project exists`() = runBlocking {
        newRepository()
        write(MemoryScopes.projectScope(projectA), "/topics/a.md", "A 项目发布通道")
        val searches = mutableListOf<String>()
        val off = projectAssistant(projectA).copy(enableMemory = false)

        assertNull(buildRecallInjection(off, "发布通道", false, store(searches), conversationA1))
        assertTrue(searches.isEmpty())
    }

    @Test
    fun `fork copies session memory once and branches evolve independently`() = runBlocking {
        newRepository()
        val source = MemoryScopes.sessionScope(conversationA1)
        val fork = MemoryScopes.sessionScope(conversationA2)
        write(source, "/topics/session.md", "分叉前的会话结论：先做迁移")

        assertEquals(1, repository.copyScope(source, fork))
        val copied = repository.getFiles(fork).single()
        assertEquals("/topics/session.md", copied.path)
        assertEquals(0, repository.copyScope(source, fork))
        assertEquals(1, repository.getFiles(fork).size)

        repository.writeFile(
            fork,
            "/topics/session.md",
            "---\ntitle: 记录\n---\n\n- [stated] 分叉后的会话结论：先做回滚",
            copied.version,
        )
        assertTrue(repository.getFile(source, "/topics/session.md")!!.content.contains("先做迁移"))
        assertTrue(repository.getFile(fork, "/topics/session.md")!!.content.contains("先做回滚"))
    }
}
