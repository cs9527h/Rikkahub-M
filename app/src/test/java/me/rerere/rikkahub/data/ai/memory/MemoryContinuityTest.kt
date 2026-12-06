package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.test.runTest
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.estimateTokenCount
import me.rerere.rikkahub.data.ai.buildSystemPrompt
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * 四层连续性里「核心关系记忆 + 近期衔接 + 动态长期记忆」的装配用例。
 *
 * 断言的是**最终请求里会出现什么文本**，不是数据库里有没有行。核心层必须在一句「你好」时
 * 也能带上稳定的用户认知；近期层只在继续/指代前事时出现，而且不读全量历史、不重复已整理内容。
 */
class MemoryContinuityTest {

    private val assistant = Assistant(name = "A", enableMemory = true, memoryRecallTokenBudget = 2_000)
    private val scope = assistant.id.toString()

    private val preferences = """
        ---
        name: preferences
        description: 回答风格偏好
        ---

        - [stated] 回答尽量短，先给结论，不要客套
    """.trimIndent()

    private val profile = """
        ---
        name: profile
        description: 用户的基本情况
        ---

        - [stated] 我在杭州做 Android 开发，主要用 Kotlin 和 Compose
        - [stated] 长期目标是独立完成 Rikkahub-M 的 2.x 系列
    """.trimIndent()

    private val ongoing = """
        ---
        name: rikkahub
        title: Rikkahub-M
        description: 正在维护的项目
        ---

        ## 当前状态

        - [stated] 2.2.4 在做跨会话人格连续性
        - [stated] 还没写完四层记忆架构
    """.trimIndent()

    private fun repository() = MemoryRepository(FakeMemoryDAO())

    private suspend fun seed(repo: MemoryRepository) {
        repo.writeFile(scope, "/preferences.md", preferences, MemoryRepository.NEW_FILE_VERSION)
        repo.writeFile(scope, "/profile.md", profile, MemoryRepository.NEW_FILE_VERSION)
        repo.writeFile(scope, "/areas/rikkahub.md", ongoing, MemoryRepository.NEW_FILE_VERSION)
    }

    private class Store(
        private val repository: MemoryRepository,
        private val searchFiles: List<me.rerere.rikkahub.data.model.MemoryFile> = emptyList(),
    ) : MemoryRecallStore {
        var searched = 0
        var read = 0
        var listed = 0

        override suspend fun search(scope: String, query: String): RecallResult {
            searched++
            return RecallResult(searchFiles, searchFiles.size, 0, query, broad = false, filterReasons = emptyMap())
        }

        override suspend fun file(scope: String, path: String) =
            repository.getFile(scope, path).also { read++ }

        override suspend fun list(scope: String, prefix: String, limit: Int) =
            repository.listForChat(scope, prefix, limit).also { listed++ }
    }

    private class Recent(var threads: List<RecentThread> = emptyList()) : RecentThreadSource {
        var calls = 0
        override suspend fun recentThreads(
            assistantId: Uuid,
            excludeConversationId: Uuid,
            since: Long,
            limit: Int,
        ): List<RecentThread> {
            calls++
            return threads
        }
    }

    private fun thread(
        title: String = "Rikkahub-M 2.2.4 记忆连续性",
        updatedAt: Long = System.currentTimeMillis(),
        consolidated: Boolean = false,
        assistantId: Uuid = assistant.id,
        workspaceId: String? = null,
        messages: List<RecentThreadMessage> = listOf(
            RecentThreadMessage("user", "帮我把记忆召回改成四层，先做核心关系层"),
            RecentThreadMessage("assistant", "好，核心层会每轮注入偏好和进行中的项目"),
        ),
    ) = RecentThread(
        assistantId = assistantId,
        conversationId = Uuid.random(),
        title = title,
        updatedAt = updatedAt,
        workspaceId = workspaceId,
        consolidated = consolidated,
        messages = messages,
    )

    @Test
    fun `a short greeting still carries stable relationship memory`() = runTest {
        val repo = repository()
        seed(repo)
        val store = Store(repo)
        val continuity = checkNotNull(
            buildContinuityInjection(
                assistant = assistant,
                query = "你好",
                hasTools = false,
                store = store,
                conversationId = Uuid.random(),
                recentSource = Recent(listOf(thread())),
            )
        )
        val prompt = continuity.prompt
        assertTrue("核心层必须带偏好", prompt.contains("回答尽量短"))
        assertTrue("核心层必须带稳定身份/长期目标", prompt.contains("杭州") && prompt.contains("Rikkahub-M"))
        assertTrue("进行中的事项要能接上", prompt.contains("还没写完四层记忆架构"))
        assertNull("纯问候不应把旧任务硬拉进来", continuity.recent)
        assertTrue("核心层不能为空", continuity.core != null)
    }

    @Test
    fun `a continuation request bridges the conversation that just ended`() = runTest {
        val repo = repository()
        seed(repo)
        val store = Store(repo)
        val justFinished = thread()
        val continuity = checkNotNull(
            buildContinuityInjection(
                assistant = assistant,
                query = "继续吧",
                hasTools = false,
                store = store,
                conversationId = Uuid.random(),
                recentSource = Recent(listOf(justFinished)),
            )
        )
        val recent = checkNotNull(continuity.recent)
        assertTrue("必须能接上刚结束的会话", recent.prompt.contains("Rikkahub-M 2.2.4 记忆连续性"))
        assertTrue("必须带上最后在做什么", recent.prompt.contains("核心关系层"))
        assertEquals("来源要能指回会话", 1, recent.paths.count { it.startsWith(RECENT_PATH_PREFIX) })
        assertTrue("只带有界消息", recent.excerpts.single().content.lines().size <= 4)
    }

    @Test
    fun `an unrelated new topic does not drag in old work`() = runTest {
        val repo = repository()
        seed(repo)
        val continuity = checkNotNull(
            buildContinuityInjection(
                assistant = assistant,
                query = "推荐一部适合周末看的电影",
                hasTools = false,
                store = Store(repo),
                conversationId = Uuid.random(),
                recentSource = Recent(listOf(thread(title = "修复记忆注入", messages = listOf(
                    RecentThreadMessage("user", "花生过敏的餐厅怎么选"),
                    RecentThreadMessage("assistant", "避开花生油"),
                )))),
            )
        )
        assertNull("换话题不能强行提及旧任务", continuity.recent)
        assertNotNull("但稳定人格与偏好仍然要在", continuity.core)
    }

    @Test
    fun `a consolidated conversation is not duplicated as raw recent text`() = runTest {
        val repo = repository()
        seed(repo)
        // 整理已经把这轮工作写进长期记忆，动态层能召回时不该再把原文带一遍
        val memory = me.rerere.rikkahub.data.model.MemoryFile(
            "/topics/rikkahub.md",
            "---\ntitle: Rikkahub-M\n---\n\n- [stated] 2.2.4 在做跨会话人格连续性，四层记忆架构还没写完\n",
            System.currentTimeMillis(),
        )
        val continuity = checkNotNull(
            buildContinuityInjection(
                assistant = assistant,
                query = "继续吧",
                hasTools = false,
                store = Store(repo, listOf(memory)),
                conversationId = Uuid.random(),
                recentSource = Recent(listOf(thread(consolidated = true))),
            )
        )
        assertNull("已整理的内容交给长期记忆，不重复带原文", continuity.recent)
        assertTrue("长期记忆层要顶上", continuity.prompt.contains("四层记忆架构"))
    }

    @Test
    fun `a bare continue still bridges after consolidation when recall finds nothing`() = runTest {
        val repo = repository()
        seed(repo)
        // 「继续吧」没有实词，动态层通常一条都召回不到；这时不能让连续性随整理完成而消失
        val continuity = checkNotNull(
            buildContinuityInjection(
                assistant = assistant,
                query = "继续吧",
                hasTools = false,
                store = Store(repo),
                conversationId = Uuid.random(),
                recentSource = Recent(
                    listOf(
                        thread(
                            consolidated = true,
                            messages = listOf(
                                RecentThreadMessage("user", "帮我把记忆召回改成四层"),
                                RecentThreadMessage("assistant", "先做核心关系层"),
                                RecentThreadMessage("user", "核心层先接偏好和进行中的项目"),
                                RecentThreadMessage("assistant", "好，下一步接近期衔接"),
                            ),
                        )
                    )
                ),
            )
        )
        val recent = checkNotNull(continuity.recent) { "整理完成后「继续」仍要能接上" }
        assertTrue(recent.prompt.contains("Rikkahub-M 2.2.4 记忆连续性"))
        assertEquals("补位只带最后两条，不把整段原文重复一遍", 2, recent.excerpts.single().content.lines().size)
    }

    @Test
    fun `a greeting after consolidation does not drag old work in`() = runTest {
        val repo = repository()
        seed(repo)
        val continuity = buildContinuityInjection(
            assistant = assistant,
            query = "你好",
            hasTools = false,
            store = Store(repo),
            conversationId = Uuid.random(),
            recentSource = Recent(listOf(thread(consolidated = true))),
        )
        assertNull("问候不补位", continuity?.recent)
        assertNotNull("固定人格与核心关系仍然在", continuity?.core)
    }

    @Test
    fun `truncation stops at a line boundary instead of cutting a fact in half`() {
        val text = "- [stated] 我对花生严重过敏\n- [stated] 不喝咖啡"
        val cut = truncateAtBoundary(text, 25)
        assertEquals("- [stated] 我对花生严重过敏", cut)
        assertFalse("不能把下一条事实切一半带进来", cut.contains("咖啡"))
    }

    @Test
    fun `a single long line is cut at a sentence end`() {
        val text = "回答要短。不要用列表。可以用表格。"
        assertEquals("回答要短。", truncateAtBoundary(text, 10))
        assertEquals("回答要短。不要用列表。", truncateAtBoundary(text, 14))
    }

    @Test
    fun `another assistant or another project never leaks into the bridge`() = runTest {
        val repo = repository()
        seed(repo)
        val otherAssistant = thread(assistantId = Uuid.random())
        val otherProject = thread(workspaceId = "other-project")
        val projectAssistant = assistant.copy(
            writeToProjectMemory = true,
            workspaceId = Uuid.random(),
        )
        val continuity = buildContinuityInjection(
            assistant = projectAssistant,
            query = "继续吧",
            hasTools = false,
            store = Store(repo),
            conversationId = Uuid.random(),
            projectAvailable = true,
            recentSource = Recent(listOf(otherAssistant, otherProject)),
        )
        assertNull(continuity?.recent)
    }

    @Test
    fun `all three layers share the configured token budget`() = runTest {
        val repo = repository()
        seed(repo)
        val big = me.rerere.rikkahub.data.model.MemoryFile(
            "/topics/big.md",
            "---\ntitle: 大文件\n---\n\n" + "- [stated] 很长的记忆条目\n".repeat(200),
            System.currentTimeMillis(),
        )
        val tight = assistant.copy(memoryRecallTokenBudget = 600)
        val continuity = checkNotNull(
            buildContinuityInjection(
                assistant = tight,
                query = "继续吧",
                hasTools = false,
                store = Store(repo, listOf(big)),
                conversationId = Uuid.random(),
                recentSource = Recent(listOf(thread())),
            )
        )
        assertTrue(
            "三层合计不能超过用户预算，实际 ${continuity.tokens}",
            continuity.tokens <= 600,
        )
        assertTrue(continuity.prompt.isNotBlank())
    }

    @Test
    fun `turning memory off never reads files or conversations`() = runTest {
        val repo = repository()
        seed(repo)
        val store = Store(repo)
        val recent = Recent(listOf(thread()))
        val off = assistant.copy(enableMemory = false)
        val continuity = buildContinuityInjection(
            assistant = off,
            query = "继续吧",
            hasTools = false,
            store = store,
            conversationId = Uuid.random(),
            recentSource = recent,
        )
        assertNull(continuity)
        assertEquals(0, store.searched)
        assertEquals(0, store.read)
        assertEquals(0, store.listed)
        assertEquals(0, recent.calls)
    }

    @Test
    fun `a project that no longer exists injects nothing instead of falling back`() = runTest {
        val repo = repository()
        seed(repo)
        val projectAssistant = assistant.copy(writeToProjectMemory = true, workspaceId = Uuid.random())
        val continuity = buildContinuityInjection(
            assistant = projectAssistant,
            query = "继续吧",
            hasTools = false,
            store = Store(repo),
            conversationId = Uuid.random(),
            projectAvailable = false,
            recentSource = Recent(listOf(thread())),
        )
        assertNull("项目不可用时不能拿个人库顶上", continuity)
    }

    @Test
    fun `the continuity block is a single synthetic message right after the question`() {
        val core = ContinuityBlock(
            prompt = "{\"preferences\":\"短回答\"}",
            paths = listOf("/preferences.md"),
            excerpts = listOf(RecallExcerpt("/preferences.md", "短回答")),
            includesPreferences = true,
        )
        val recent = ContinuityBlock(
            prompt = "{\"threads\":[]}",
            paths = listOf("${RECENT_PATH_PREFIX}x"),
            excerpts = emptyList(),
        )
        val injection = ContinuityInjection("scope", core, recent, null)
        val question = UIMessage.user("继续吧")
        val messages = listOf(UIMessage.system("人设"), question)
        val request = messages.withContinuityInjection(injection, question.id)
        assertEquals(3, request.size)
        assertEquals(MessageRole.USER, request[2].role)
        assertTrue(request[2].isSynthetic)
        assertEquals(question.createdAt, request[2].createdAt)
        assertEquals("用户原文保持逐字不变", question, request[1])
        assertTrue(request[2].toText().contains("短回答"))
        assertTrue(request[2].toText().contains("threads"))
        // 历史里没有这条合成消息：下一轮不会把它当成用户说过的话
        assertFalse(request.dropLast(1).any { it.isSynthetic && it.role == MessageRole.USER })
    }

    @Test
    fun `system prefix stays byte-identical when continuity changes between turns`() {
        val system = buildSystemPrompt(
            assistant = assistant,
            conversationSystemPrompt = null,
            tools = emptyList(),
            model = me.rerere.ai.provider.Model(modelId = "test", displayName = "test"),
            messages = emptyList(),
        )
        // 同一个系统消息实例，避免把随机 id 差异误判成提示词被改写
        val systemMessage = UIMessage.system(system)
        val first = listOf(systemMessage, UIMessage.user("你好"))
        val second = listOf(systemMessage, UIMessage.user("你好"), UIMessage.assistant("你好"))
        val firstBody = first.withContinuityInjection(
            ContinuityInjection("s", ContinuityBlock("core-a", emptyList(), emptyList()), null, null),
            first.last().id,
        )
        val secondBody = second.withContinuityInjection(
            ContinuityInjection("s", ContinuityBlock("core-b", emptyList(), emptyList()), null, null),
            second.first { it.role == MessageRole.USER }.id,
        )
        assertEquals("系统消息不能因记忆变化而改写", firstBody.first(), secondBody.first())
        assertEquals(first[1], firstBody[1])
        assertEquals(second[1], secondBody[1])
        assertTrue(firstBody.first { it.isSynthetic }.toText().contains("core-a"))
        assertTrue(secondBody.first { it.isSynthetic }.toText().contains("core-b"))
    }


    @Test
    fun `core card stays bounded with ten thousand memories`() = runTest {
        val many = (0 until 10_000).associate { index ->
            "/topics/topic-$index.md" to me.rerere.rikkahub.data.model.MemoryFile(
                "/topics/topic-$index.md",
                "- [stated] 条目 $index",
                System.currentTimeMillis() - index,
            )
        }
        var reads = 0
        var lists = 0
        val store = object : MemoryRecallStore {
            override suspend fun search(scope: String, query: String) =
                RecallResult(emptyList(), 0, 0, query, broad = false, filterReasons = emptyMap())

            override suspend fun file(scope: String, path: String): me.rerere.rikkahub.data.model.MemoryFile? {
                reads++
                return many[path] ?: when (path) {
                    "/preferences.md" -> me.rerere.rikkahub.data.model.MemoryFile(path, "- [stated] 短回答", 1)
                    "/profile.md" -> me.rerere.rikkahub.data.model.MemoryFile(path, "- [stated] 在杭州", 1)
                    else -> null
                }
            }

            override suspend fun list(scope: String, prefix: String, limit: Int): List<me.rerere.rikkahub.data.model.MemoryFile> {
                lists++
                return emptyList()
            }
        }
        val started = System.nanoTime()
        val card = checkNotNull(buildCoreMemoryCard(scope, store, 800))
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertTrue(card.prompt.contains("短回答"))
        assertTrue("核心层只读固定几个文件，实际 $reads", reads <= 4)
        assertEquals("目录只查一次", 1, lists)
        assertTrue("不该随着记忆总量线性变慢，实际 ${elapsedMs}ms", elapsedMs < 100)
    }

    @Test
    fun `token estimate covers CJK content instead of character count`() {
        val cjk = "记忆".repeat(100)
        val budget = ContinuityBudget(1_000)
        assertEquals(1_000, budget.total)
        assertTrue(estimateTokenCount(cjk) >= 150)
    }
}
