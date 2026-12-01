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
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.TextGenerationResult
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
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.memoryId
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    fun `three turns keep the system message and sent history unchanged`() = runBlocking {
        val first = UIMessage.user("我的项目用什么技术栈？")
        val turn1 = send(listOf(first))
        val reply1 = UIMessage.assistant("Kotlin 和 Compose。")

        val second = UIMessage.user("那数据库呢？")
        val turn2 = send(listOf(first, reply1, second))
        val reply2 = UIMessage.assistant("Room。")
        val third = UIMessage.user("发布流程呢？")
        val turn3 = send(listOf(first, reply1, second, reply2, third))

        // 系统消息：三轮逐字相同，召回内容不在里面
        assertEquals(MessageRole.SYSTEM, turn1.first().role)
        assertEquals(turn1.systemText(), turn2.systemText())
        assertEquals(turn1.systemText(), turn3.systemText())
        assertTrue(turn1.systemText().contains(systemPrompt))
        assertFalse("召回数据不能进系统消息", turn1.systemText().contains(RECALL_MARKER))

        // 已经发过的那条用户消息，在后续请求里不再被改写：本轮召回只追加在本轮最新消息末尾
        val users1 = turn1.userTexts()
        val users2 = turn2.userTexts()
        val users3 = turn3.userTexts()
        assertEquals(6, users1.size + users2.size + users3.size)
        assertEquals("历史保持原始文本", first.toText(), users2[0])
        assertFalse("上一轮注入的召回不能写回历史", users2[0].contains(RECALL_MARKER))
        assertEquals("历史保持原始文本", second.toText(), users3[1])
        assertFalse(users3[1].contains(RECALL_MARKER))

        // 召回只在本轮最新一条用户消息的末尾，原问题完整保留在前面
        assertTrue(users1[0].startsWith(first.toText()))
        assertTrue(users1[0].contains(RECALL_MARKER))
        assertTrue(users3[2].startsWith(third.toText()))
        assertTrue(users3[2].contains(RECALL_MARKER))
        assertEquals("只有最新一条用户消息带召回", 1, turn3.count { it.toText().contains(RECALL_MARKER) })
    }

    @Test
    fun `regenerating the same turn produces a byte identical request`() = runBlocking {
        val first = UIMessage.user("我的项目用什么技术栈？")
        val history = listOf(first, UIMessage.assistant("Kotlin 和 Compose。"), UIMessage.user("数据库呢？"))
        val a = send(history)
        val b = send(history)
        assertEquals(a.map { it.toText() }, b.map { it.toText() })
        assertEquals(a.map { it.role }, b.map { it.role })
    }

    @Test
    fun `branching keeps the shared history and system message identical`() = runBlocking {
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
    fun `memory off removes recall everywhere and keeps the persona prefix`() = runBlocking {
        val off = assistant.copy(enableMemory = false)
        val request = send(listOf(UIMessage.user("我的项目用什么技术栈？")), turn(off))
        val all = request.joinToString("\n") { it.toText() }
        assertFalse(all.contains(RECALL_MARKER))
        assertTrue(request.first().toText().contains(systemPrompt))
        assertFalse("关掉记忆就不该出现记忆写入规则", request.first().toText().contains("Use memory_read"))
    }

    @Test
    fun `memory changed in the background only rewrites the newest user message`() = runBlocking {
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
        assertTrue(after.userTexts()[1].startsWith(second.toText()))
        assertTrue(after.userTexts()[1].contains("/topics/deploy.md"))
    }

    @Test
    fun `deleted memory disappears from the next request and comes back after restore`() = runBlocking {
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
    fun `tool and memory instructions stay in the stable system message`() = runBlocking {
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
    fun `request params keep the session key and current user id`() = runBlocking {
        val request = UIMessage.user("我的项目用什么技术栈？")
        val turn = turn()
        send(listOf(request), turn)
        val params = provider.paramsList.last()
        assertEquals(turn.conversationId.toString(), params.sessionId)
        assertEquals(request.id.toString(), params.currentUserMessageId)
        assertNotNull(params.tools)
        assertTrue("工具定义属于请求前缀，不能随轮次增删", params.tools.any { it.name == "fixture_lookup" })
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
