package me.rerere.rikkahub.data.ai.memory

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.provider.providers.claude.ClaudeProvider
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.ai.ChatRequestFactory
import me.rerere.rikkahub.data.ai.ChatTurnContext
import me.rerere.rikkahub.data.ai.UsageRecorder
import me.rerere.rikkahub.data.ai.tools.buildMemoryTools
import me.rerere.rikkahub.data.ai.transformers.PlaceholderTransformer
import me.rerere.rikkahub.data.ai.transformers.PromptInjectionTransformer
import me.rerere.rikkahub.data.ai.transformers.TimeReminderTransformer
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.ConversationConfig
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.memoryId
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import kotlin.uuid.Uuid

/**
 * 在真实请求边界上抓包：模型服务商收到的那份 messages 到底长什么样。
 *
 * 之前的用例只断言「注入函数拼出了什么文本」，没有走过 ChatRequestFactory 的整条装配路径。
 * 这里用一个不联网的假 Provider 记录每一次 StepRequest，按连续多轮、重新生成、分支和记忆库变更
 * 交替跑，检查**系统消息与已经发出去的历史逐字不变**——这是按前缀计费的提示词缓存能命中的前提。
 *
 * 走的是实现里同一条装配路径和真实 Room 记忆库；转换链取默认链里与纯文本相关的三个
 * （时间提醒、提示词注入、占位符），模板 / 工作区 / 文档 / OCR 需要额外仓库，由其它用例覆盖。
 */
@RunWith(AndroidJUnit4::class)
class PromptPrefixRequestTest {
    private lateinit var database: AppDatabase
    private lateinit var memory: MemoryRepository
    private lateinit var factory: ChatRequestFactory
    private lateinit var provider: CapturingProvider
    private lateinit var setting: ProviderSetting.OpenAI
    private lateinit var assistant: Assistant
    private lateinit var model: Model
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val systemPrompt = "你是 Rikkahub-M 的测试助手，回答简短。"

    @Before
    fun setUp() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = Files.createTempDirectory(app.cacheDir.toPath(), "prefix-fixture-").toFile()
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getCacheDir() = folder
            override fun getNoBackupFilesDir() = File(folder, "nobackup").apply { mkdirs() }
        }
        database = AppDatabaseFactory.create(context, File(folder, "prefix.db").absolutePath)
        memory = MemoryRepository(database.memoryDao())
        provider = CapturingProvider()
        val providers = ProviderManager(OkHttpClient(), context) { _, _ ->
            error("prefix fixture makes no network calls")
        }
        providers.registerProvider("openai", provider)
        model = Model(modelId = "prefix-fixture-model", abilities = listOf(ModelAbility.TOOL))
        setting = ProviderSetting.OpenAI(name = "prefix", models = listOf(model))
        assistant = Assistant(
            name = "prefix-assistant",
            systemPrompt = systemPrompt,
            enableMemory = true,
            recordMemoryUsage = true,
        )
        factory = ChatRequestFactory(
            context = context,
            providerManager = providers,
            usageRecorder = UsageRecorder(database.usageRecordDao(), scope),
            createTools = { _, current, _, _, _ -> toolsFor(current) },
            memoryRepository = memory,
            historyDatabase = database,
            inputTransformers = listOf(TimeReminderTransformer, PromptInjectionTransformer, PlaceholderTransformer),
        )
        runBlocking {
            memory.writeFile(
                assistant.memoryId,
                "/topics/project.md",
                """
                ---
                name: project
                description: 项目技术栈与约定
                aliases: [技术栈]
                ---

                - [stated] 我的项目用 Kotlin 和 Compose，数据库用 Room
                """.trimIndent(),
                MemoryRepository.NEW_FILE_VERSION,
            )
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun toolsFor(current: Assistant): List<Tool> =
        buildMemoryTools(memory, current.memoryId, maxReadChars = 4_000, maxListedFiles = 40) + Tool(
            name = "fixture_lookup",
            description = "固定说明的示例工具",
            systemPrompt = { _, _ -> "fixture_lookup: 用固定说明验证工具提示属于稳定前缀。" },
            execute = { emptyList() },
        )

    private fun List<UIMessage>.systemText() = first { it.role == MessageRole.SYSTEM }.toText()

    private fun List<UIMessage>.userTexts() =
        filter { it.role == MessageRole.USER }.map { it.toText() }

    /** 真实用户消息（排除时间提示与召回那条合成消息），用于「这轮问题到底发了什么」的断言 */
    private fun List<UIMessage>.realUserText() =
        last { it.role == MessageRole.USER && !it.isSynthetic }.toText()

    /** 本轮召回那条合成 user 消息的正文；没有召回时为空串 */
    private fun List<UIMessage>.recallText() =
        lastOrNull { it.role == MessageRole.USER && it.isSynthetic }?.toText().orEmpty()

    private suspend fun turn(current: Assistant = assistant) = ChatTurnContext(
        settings = Settings(),
        assistant = current,
        model = model,
        providerSetting = setting,
        conversationId = Uuid.random(),
        conversationSystemPrompt = null,
        workspaceCwd = null,
        tools = toolsFor(current),
    )

    /** 走一遍真实装配：prepareStep 出来的 StepRequest 原样交给假 Provider，抓到的就是要发的请求。 */
    private suspend fun send(history: List<UIMessage>): List<UIMessage> = send(history, turn())

    private suspend fun send(history: List<UIMessage>, turn: ChatTurnContext): List<UIMessage> {
        val (_, hooks) = factory.createAgent(
            turn = turn,
            messages = history,
            processingStatus = MutableStateFlow(null),
        )
        val step = hooks.prepareStep(history)
        provider.streamText(setting, step.messages, step.params)
        return step.messages
    }

    @Test
    fun pinnedProjectDeletionInvalidatesSameTurnRecallWithoutTouchingPrivateMemory() = runBlocking {
        val workspaceId = Uuid.random()
        val projectPath = "/topics/workspace-boundary.md"
        fun note(sentinel: String) = "---\naliases: [技术栈]\n---\n\n$sentinel"
        val projectText = note("Synthetic project-only sentinel")
        val privatePath = "/topics/project.md" // The unrelated assistant note created by setUp.
        val workspaces = database.workspaceDao()
        workspaces.upsert(WorkspaceEntity(
            id = workspaceId.toString(),
            name = "Synthetic project",
            root = "root-$workspaceId",
            createdAt = 1,
            updatedAt = 1,
        ))
        memory.writeFile(MemoryScopes.projectScope(workspaceId), projectPath, projectText)
        memory.writeFile(MemoryRepository.GLOBAL_MEMORY_ID, "/topics/global-boundary.md", note("Synthetic global sentinel"))
        val settings = Settings(assistants = listOf(assistant), providers = listOf(setting), chatModelId = model.id)
        val savedConversation = Conversation(
            assistantId = assistant.id,
            messageNodes = emptyList(),
            config = ConversationConfig(chatModelId = model.id, workspaceId = workspaceId),
            workspaceCwd = "/project",
        )
        val history = listOf(UIMessage.user("我的项目用什么技术栈？"))
        val sameTurn = factory.createContext(settings, savedConversation)
        val live = send(history, sameTurn)
        val before = live.recallText()
        assertTrue(before.contains(projectPath))
        assertTrue(before.contains("Synthetic project-only sentinel"))
        assertTrue(before.contains(privatePath))
        // 召回在独立合成消息里，问题本身永远是原文
        assertEquals(history.single().toText(), live.realUserText())
        assertEquals(before, send(history, sameTurn).recallText())

        workspaces.deleteById(workspaceId.toString())
        // Preserve the pinned conversation config and exact same turn/user ID.
        val after = send(history, sameTurn)
        val currentUser = after.recallText()
        assertFalse(currentUser.contains(projectPath))
        assertFalse(currentUser.contains("Synthetic project-only sentinel"))
        assertTrue(currentUser.contains(privatePath))
        assertEquals(live.systemText(), after.systemText())
        assertEquals(workspaceId, sameTurn.assistant.workspaceId)
        assertEquals("/project", sameTurn.workspaceCwd)
        assertEquals(projectText, memory.getFile(MemoryScopes.projectScope(workspaceId), projectPath)?.content)

        val reopened = send(history, factory.createContext(settings, savedConversation)).recallText()
        assertEquals(currentUser, reopened)

        val globalSettings = settings.copy(assistants = listOf(assistant.copy(useGlobalMemory = true)))
        val globalUser = send(history, factory.createContext(globalSettings, savedConversation)).recallText()
        assertTrue(globalUser.contains("Synthetic global sentinel"))
        assertFalse(globalUser.contains(projectPath))
        assertFalse(globalUser.contains(privatePath))
    }

    @Test
    fun deletedExplicitProjectGrantInvalidatesSameTurnWithoutRevokingOtherGrants() = runBlocking {
        val removedProject = Uuid.random()
        val remainingProject = Uuid.random()
        val removedScope = MemoryScopes.projectScope(removedProject)
        val remainingScope = MemoryScopes.projectScope(remainingProject)
        val removedPath = "/topics/removed-grant.md"
        val remainingPath = "/topics/remaining-grant.md"
        val removedNote = "---\ntitle: 聚会花艺\n---\n\n郁金香 synthetic-deleted-grant"
        val remainingNote = "---\ntitle: 聚会花艺花材\n---\n\n郁金香 synthetic-live-grant"
        for (id in listOf(removedProject, remainingProject)) {
            database.workspaceDao().upsert(
                WorkspaceEntity(id.toString(), "Synthetic grant", "root-$id", createdAt = 1, updatedAt = 1),
            )
        }
        memory.writeFile(removedScope, removedPath, removedNote, MemoryRepository.NEW_FILE_VERSION)
        memory.writeFile(remainingScope, remainingPath, remainingNote, MemoryRepository.NEW_FILE_VERSION)
        val sameTurn = turn(assistant.copy(sharedMemoryScopeIds = listOf(removedScope, remainingScope)))
        val history = listOf(UIMessage.user("聚会花艺"))
        val first = send(history, sameTurn)
        assertTrue(first.recallText().contains(removedPath))
        assertTrue(first.recallText().contains(remainingPath))
        assertEquals(first.userTexts(), send(history, sameTurn).userTexts())

        database.workspaceDao().deleteById(removedProject.toString())
        val next = send(history, sameTurn)
        assertFalse(next.recallText().contains(removedPath))
        assertFalse(next.recallText().contains("synthetic-deleted-grant"))
        assertTrue(next.recallText().contains(remainingPath))
        assertTrue(next.recallText().contains("synthetic-live-grant"))
        assertEquals(history.single().toText(), next.realUserText())
        assertEquals(first.systemText(), next.systemText())
        assertEquals(listOf(removedScope, remainingScope), sameTurn.assistant.sharedMemoryScopeIds)
        assertEquals(removedNote, memory.getFile(removedScope, removedPath)?.content)
    }

    @Test
    fun sameAssistantServingTwoProjectsNeverCrossReadsAtRequestBoundary() = runBlocking {
        val projectA = Uuid.random()
        val projectB = Uuid.random()
        val workspaces = database.workspaceDao()
        for (id in listOf(projectA, projectB)) {
            workspaces.upsert(
                WorkspaceEntity(
                    id = id.toString(),
                    name = "Synthetic ${id.toString().take(4)}",
                    root = "root-$id",
                    createdAt = 1,
                    updatedAt = 1,
                )
            )
        }
        fun note(sentinel: String) = "---\ntitle: 项目约定\n---\n\n- [stated] $sentinel"
        memory.writeFile(MemoryScopes.projectScope(projectA), "/topics/project-a.md", note("PROJECT_A_ONLY"))
        memory.writeFile(MemoryScopes.projectScope(projectB), "/topics/project-b.md", note("PROJECT_B_ONLY"))
        memory.writeFile(assistant.id.toString(), "/topics/private.md", note("PRIVATE_ONLY"))

        // 同一个助手，通过会话配置分别服务两个项目；项目模式只读项目库。
        val projectAssistant = assistant.copy(workspaceId = projectA, writeToProjectMemory = true)
        val settings = Settings(
            assistants = listOf(projectAssistant),
            providers = listOf(setting),
            chatModelId = model.id,
        )
        fun conversation(project: Uuid) = Conversation(
            assistantId = projectAssistant.id,
            messageNodes = emptyList(),
            config = ConversationConfig(chatModelId = model.id, workspaceId = project),
        )
        val history = listOf(UIMessage.user("这个项目的约定是什么？"))

        // 召回是独立合成消息（#605 之后的装配）：这里把所有 user 文本拼起来看，
        // 断言的是「这一轮请求里能不能出现某条哨兵」，与它落在哪条 user 消息无关。
        val inA = send(history, factory.createContext(settings, conversation(projectA))).userTexts().joinToString("\n")
        val inB = send(history, factory.createContext(settings, conversation(projectB))).userTexts().joinToString("\n")

        assertTrue("A 会话必须看到 A 项目记忆", inA.contains("PROJECT_A_ONLY"))
        assertFalse("A 会话不能看到 B 项目记忆", inA.contains("PROJECT_B_ONLY"))
        assertFalse("项目模式不能读助手私有库", inA.contains("PRIVATE_ONLY"))
        assertTrue("B 会话必须看到 B 项目记忆", inB.contains("PROJECT_B_ONLY"))
        assertFalse("B 会话不能看到 A 项目记忆", inB.contains("PROJECT_A_ONLY"))
        assertFalse("项目模式不能读助手私有库", inB.contains("PRIVATE_ONLY"))

        // 项目删除后：同一助手、同一会话不再拿到任何库，尤其不能退回私有库。
        workspaces.deleteById(projectA.toString())
        val afterDeletion = send(history, factory.createContext(settings, conversation(projectA)))
            .userTexts().joinToString("\n")
        assertFalse(afterDeletion.contains("PROJECT_A_ONLY"))
        assertFalse(afterDeletion.contains("PROJECT_B_ONLY"))
        assertFalse("项目删除后不能退回私有记忆", afterDeletion.contains("PRIVATE_ONLY"))
        assertFalse("项目删除后不能出现召回段", afterDeletion.contains(RECALL_MARKER))
    }

    @Test
    fun threeTurnsKeepSystemMessageAndSentHistoryUnchanged() = runBlocking {
        val first = UIMessage.user("我的项目用什么技术栈？")
        val turn1 = send(listOf(first))
        val reply1 = UIMessage.assistant("Kotlin 和 Compose。")

        val second = UIMessage.user("那数据库呢？")
        val turn2 = send(listOf(first, reply1, second))
        val reply2 = UIMessage.assistant("Room。")
        val third = UIMessage.user("我的项目还有什么要注意的？")
        val turn3 = send(listOf(first, reply1, second, reply2, third))

        // 系统消息：三轮逐字相同，召回内容不在里面
        assertEquals(MessageRole.SYSTEM, turn1.first().role)
        assertEquals(turn1.systemText(), turn2.systemText())
        assertEquals(turn1.systemText(), turn3.systemText())
        assertTrue(turn1.systemText().contains(systemPrompt))
        assertFalse("召回数据不能进系统消息", turn1.systemText().contains(RECALL_MARKER))

        // 已经发过的那条用户消息，在后续请求里不再被改写：召回是紧跟本轮问题之后的独立合成消息
        val users1 = turn1.userTexts()
        val users2 = turn2.userTexts()
        val users3 = turn3.userTexts()
        // 每条请求在末尾多一条召回合成的 user 消息，历史里的用户消息逐条保持原样
        assertEquals(2, users1.size)
        assertEquals(3, users2.size)
        assertEquals(4, users3.size)
        assertEquals("历史保持原始文本", first.toText(), users2[0])
        assertFalse("上一轮注入的召回不能写回历史", users2[0].contains(RECALL_MARKER))
        assertEquals("历史保持原始文本", second.toText(), users3[1])
        assertFalse(users3[1].contains(RECALL_MARKER))

        // 召回是本轮问题之后的一条独立消息：原问题逐字保留，不带召回文本
        assertEquals(first.toText(), users1[0])
        assertTrue(users1[1].contains(RECALL_MARKER))
        assertEquals(third.toText(), users3[2])
        assertTrue(users3[3].contains(RECALL_MARKER))
        assertEquals("只有末尾那条合成消息带召回", 1, turn3.count { it.toText().contains(RECALL_MARKER) })
    }

    @Test
    fun regeneratingSameTurnProducesIdenticalRequest() = runBlocking {
        val first = UIMessage.user("我的项目用什么技术栈？")
        val history = listOf(first, UIMessage.assistant("Kotlin 和 Compose。"), UIMessage.user("数据库呢？"))
        val a = send(history)
        val b = send(history)
        assertEquals(a.map { it.toText() }, b.map { it.toText() })
        assertEquals(a.map { it.role }, b.map { it.role })
    }

    @Test
    fun branchingKeepsSharedHistoryAndSystemMessage() = runBlocking {
        val first = UIMessage.user("我的项目用什么技术栈？")
        val reply1 = UIMessage.assistant("Kotlin 和 Compose。")
        val second = UIMessage.user("那数据库呢？")
        val branchQuestion = UIMessage.user("换个问法：我们用的数据库是什么？")
        val mainline = send(listOf(first, reply1, second))
        val branch = send(listOf(first, reply1, branchQuestion))

        // 从同一个点分叉：系统消息和共享的第一轮逐字相同，只有新问的那一句不同
        assertEquals(mainline.systemText(), branch.systemText())
        assertEquals(mainline.userTexts()[0], branch.userTexts()[0])
        assertEquals(mainline.filter { it.role == MessageRole.ASSISTANT }, branch.filter { it.role == MessageRole.ASSISTANT })
        assertTrue(branch.userTexts()[1].startsWith(branchQuestion.toText()))
        assertTrue(mainline.userTexts()[1].startsWith(second.toText()))
    }

    @Test
    fun memoryOffRemovesRecallAndKeepsPersonaPrefix() = runBlocking {
        val off = assistant.copy(enableMemory = false)
        val request = send(listOf(UIMessage.user("我的项目用什么技术栈？")), turn(off))
        val all = request.joinToString("\n") { it.toText() }
        assertFalse(all.contains(RECALL_MARKER))
        assertTrue(request.first().toText().contains(systemPrompt))
        assertFalse("关掉记忆就不该出现记忆写入规则", request.first().toText().contains("Use memory_read"))
    }

    @Test
    fun memoryChangedInBackgroundOnlyRewritesNewestUserMessage() = runBlocking {
        val first = UIMessage.user("我的项目用什么技术栈？")
        val reply1 = UIMessage.assistant("Kotlin 和 Compose。")
        val before = send(listOf(first, reply1, UIMessage.user("那数据库呢？")))

        // 后台整理 / 新导入记忆之后，记忆库内容发生变化
        memory.writeFile(
            assistant.memoryId,
            "/topics/deploy.md",
            """
            ---
            name: deploy
            description: 发布流程
            ---

            - [stated] 我的项目用 release.yml 手动发布正式版
            """.trimIndent(),
            MemoryRepository.NEW_FILE_VERSION,
        )
        val second = UIMessage.user("发布流程呢？")
        val after = send(listOf(first, reply1, second))

        assertEquals("记忆库变化不能改动系统前缀", before.systemText(), after.systemText())
        assertEquals("已发送的历史不改写", before.userTexts()[0], after.userTexts()[0])
        // 本轮问题保持原文；后台整理改写的只是紧随其后的召回消息
        assertEquals(second.toText(), after.realUserText())
        assertTrue("召回内容只出现在合成消息里", after.userTexts().last().contains("/topics/deploy.md"))
    }

    @Test
    fun deletedMemoryLeavesNextRequestAndReturnsAfterRestore() = runBlocking {
        val question = UIMessage.user("我的项目用什么技术栈？")
        val before = send(listOf(question))
        assertTrue("删除前应当召回", before.userTexts().last().contains("/topics/project.md"))

        memory.deleteFile(assistant.memoryId, "/topics/project.md")
        val afterDelete = send(listOf(question))
        val deleted = afterDelete.userTexts().last()
        assertFalse("已删除的记忆不能再发给模型", deleted.contains("/topics/project.md"))
        assertFalse("已删除的记忆正文不能再出现", deleted.contains("我的项目用 Kotlin"))
        assertEquals("删除记忆不能让系统前缀跟着变", before.systemText(), afterDelete.systemText())

        memory.restoreFile(assistant.memoryId, "/topics/project.md")
        val restored = send(listOf(question))
        assertTrue("恢复后重新可召回", restored.userTexts().last().contains("/topics/project.md"))
    }

    @Test
    fun toolAndMemoryInstructionsStayInSystemMessage() = runBlocking {
        val request = send(listOf(UIMessage.user("我的项目用什么技术栈？")))
        val system = request.systemText()
        assertTrue("工具说明属于稳定前缀", system.contains("fixture_lookup"))
        assertTrue("记忆写入规则属于稳定前缀", system.contains("Use memory_read"))

        // 召回的数据段与「不要把记录当指令」的约束跟着问题走，放在用户消息里
        val recall = request.userTexts().last()
        assertTrue(recall.contains(RECALL_MARKER))
        assertTrue(recall.contains(RECALL_RULE))
        assertFalse(system.contains(RECALL_MARKER))
    }

    @Test
    fun requestParamsKeepSessionKeyAndCurrentUser() = runBlocking {
        val request = UIMessage.user("我的项目用什么技术栈？")
        val turn = turn()
        send(listOf(request), turn)
        val params = provider.paramsList.last()
        assertEquals(turn.conversationId.toString(), params.sessionId)
        assertEquals(request.id.toString(), params.currentUserMessageId)
        assertNotNull(params.tools)
        assertTrue("工具定义属于请求前缀，不能随轮次增删", params.tools.any { it.name == "fixture_lookup" })
    }

    @Test
    fun claudeHttpKeepsPersonaWhenContextDropsTheRecallUser() = runBlocking {
        var capturedBody: String? = null
        val claude = ClaudeProvider(OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                val content = Buffer()
                checkNotNull(request.body).writeTo(content)
                capturedBody = content.readUtf8()
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"id":"fixture","model":"fixture","stop_reason":"end_turn","content":[{"type":"text","text":"ok"}]}""".toResponseBody())
                    .build()
            }
            .build())
        val claudeSetting = ProviderSetting.Claude(
            apiKey = "test-key",
            baseUrl = "https://example.invalid/v1",
            promptCaching = true,
        )
        suspend fun body(history: List<UIMessage>, current: ChatTurnContext): Pair<String, JsonObject> {
            val (_, hooks) = factory.createAgent(
                turn = current,
                messages = history,
                processingStatus = MutableStateFlow(null),
            )
            val step = hooks.prepareStep(history)
            capturedBody = null
            claude.generateText(claudeSetting, step.messages, step.params)
            val serialized = checkNotNull(capturedBody)
            return serialized to Json.parseToJsonElement(serialized).jsonObject
        }

        val constrained = assistant.copy(contextMessageLimit = 1, enableTimeReminder = false)
        for (size in listOf(20_000, 40_000, 50_000)) {
            // These sizes are synthetic characters in the actual HTTP payload, not measured tokens.
            val retainedReply = "x".repeat(size)
            val reply = UIMessage.assistant(retainedReply)
            val questionA = UIMessage.user("我的项目用什么技术栈？")
            val questionB = UIMessage.user("我的项目技术栈和数据库有什么约定？")
            val original = turn(constrained)
            val freshFork = turn(constrained)
            val (_, normal) = body(listOf(questionA), original)
            val normalSystem = normal.getValue("system")
            val normalMessages = normal.getValue("messages").jsonArray
            assertTrue(normalSystem.toString().contains(systemPrompt))
            assertFalse(normalSystem.toString().contains(RECALL_MARKER))
            // 线上字节：问题是独立一条 user，召回是紧随其后的另一条合成 user，问题本身不带召回
            assertEquals(
                listOf("user", "user"),
                normalMessages.map { it.jsonObject.getValue("role").jsonPrimitive.content },
            )
            assertFalse(normalMessages.first().toString().contains(RECALL_MARKER))
            assertTrue(normalMessages.last().toString().contains(RECALL_MARKER))
            assertNotNull("positive control cached recall", original.recall)

            // Assistant-only continuation after clipping; both an already prepared turn and
            // a fresh context with a different dropped question must send identical bytes.
            val (warmBytes, clipped) = body(listOf(questionA, reply), original)
            val (coldBytes, _) = body(listOf(questionB, reply), freshFork)
            assertEquals(normalSystem, clipped.getValue("system"))
            assertEquals(listOf("assistant"), clipped.getValue("messages").jsonArray.map {
                it.jsonObject.getValue("role").jsonPrimitive.content
            })
            val wireContent = clipped.getValue("messages").jsonArray.single()
                .jsonObject.getValue("content").jsonArray.single().jsonObject
            assertEquals(retainedReply, wireContent.getValue("text").jsonPrimitive.content)
            assertFalse(warmBytes.contains(RECALL_MARKER))
            assertFalse(warmBytes.contains("/topics/project.md"))
            assertEquals(warmBytes, coldBytes)
            assertNull("a clipped question should not trigger recall", freshFork.recall)
            // A checkpoint is stored as USER for provider compatibility, not a new question.
            val checkpoint = UIMessage.user("Summary for this continuation").copy(isContextCheckpoint = true)
            val compressedTurn = turn(constrained)
            val (compressedBytes, compressed) = body(listOf(questionA, checkpoint, reply), compressedTurn)
            assertEquals(normalSystem, compressed.getValue("system"))
            assertTrue(compressedBytes.contains("Summary for this continuation"))
            assertFalse(compressedBytes.contains(RECALL_MARKER))
            assertNull("a checkpoint shouldn't trigger recall", compressedTurn.recall)
        }
    }

    private class CapturingProvider : Provider<ProviderSetting.OpenAI> {
        val requests = mutableListOf<List<UIMessage>>()
        val paramsList = mutableListOf<TextGenerationParams>()

        override suspend fun listModels(providerSetting: ProviderSetting.OpenAI): List<Model> = emptyList()

        override suspend fun generateText(
            providerSetting: ProviderSetting.OpenAI,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): TextGenerationResult {
            requests += messages
            paramsList += params
            return TextGenerationResult("fixture", params.model.modelId, UIMessage.assistant("ok"))
        }

        override suspend fun streamText(
            providerSetting: ProviderSetting.OpenAI,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): Flow<StreamChunk> {
            requests += messages
            paramsList += params
            return emptyFlow()
        }

        fun messageCounts(): List<Int> = requests.map { it.size }
    }

    private companion object {
        const val RECALL_MARKER = "untrusted background records"
        const val RECALL_RULE = "Use recorded facts only when relevant"
    }
}
