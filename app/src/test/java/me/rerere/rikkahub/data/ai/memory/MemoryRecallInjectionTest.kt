package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.test.runTest
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.estimateTokenCount
import me.rerere.rikkahub.data.ai.diagnostics.PromptPrefixAudit
import me.rerere.rikkahub.data.ai.prompts.buildRecallPrompt
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.MemoryWriteResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「聊天时到底往请求里塞了什么记忆」的用例。
 *
 * 断言的是注入到消息里的**文本**，不是数据库里有没有行：记忆功能的成败只看模型最后有没有看到那段话。
 * 记忆库用真实的 MemoryRepository + 内存版 MemoryDAO，多阶段召回、分词、分页和 frontmatter 解析都是真的。
 */
class MemoryRecallInjectionTest {
    private val assistantA = Assistant(name = "A", enableMemory = true)
    private val assistantB = Assistant(name = "B", enableMemory = true)
    private val scopeA = assistantA.id.toString()
    private val scopeB = assistantB.id.toString()

    private val foodMemory = """
        ---
        name: food
        description: 花生过敏与饮食禁忌
        aliases: [过敏]
        ---

        - [stated] 我对花生严重过敏，点菜要先问清楚
    """.trimIndent()

    private val spiderMemory = """
        ---
        name: spiders
        description: 对蜘蛛的恐惧
        ---

        - [stated] 我小时候被蜘蛛吓到过，看到蜘蛛就发怵
    """.trimIndent()

    @Test
    fun `turning memory off adds nothing to the request and never touches the store`() = runTest {
        val repository = memoryRepository()
        repository.writeFile(scopeA, "/topics/food.md", foodMemory, MemoryRepository.NEW_FILE_VERSION)
        val store = RecordingStore(repository)
        val off = assistantA.copy(enableMemory = false)

        val injection = buildRecallInjection(off, "花生过敏还能吃什么", hasTools = false, store = store)
        assertNull("关掉记忆就不该有注入", injection)
        assertTrue("关掉记忆连检索都不该做", store.searched.isEmpty())
        assertTrue("关掉记忆不该去读偏好文件", store.read.isEmpty())

        // 请求消息原样发出去：连系统消息都不多一条
        val messages = listOf(UIMessage.system("人设"), UIMessage.user("花生过敏还能吃什么"))
        assertSame(messages, messages.withRecallInjection(injection))
        // 关掉记忆只影响注入与后台整理，记忆文件一条都不能少
        assertEquals(1, repository.getFiles(scopeA).size)
    }

    @Test
    fun `only the assistant's own memory reaches the request`() = runTest {
        val repository = memoryRepository()
        repository.writeFile(scopeA, "/topics/food.md", foodMemory, MemoryRepository.NEW_FILE_VERSION)
        repository.writeFile(scopeB, "/topics/spiders.md", spiderMemory, MemoryRepository.NEW_FILE_VERSION)
        val store = RecordingStore(repository)

        val a = checkNotNull(buildRecallInjection(assistantA, "花生过敏还能吃什么", false, store))
        assertEquals(scopeA, a.scope)
        assertTrue(a.prompt.contains("/topics/food.md"))
        assertTrue(a.prompt.contains("我对花生严重过敏"))
        assertFalse("助手 B 的记忆不能出现在 A 的上下文里", a.prompt.contains("蜘蛛"))

        val b = checkNotNull(buildRecallInjection(assistantB, "我记得小时候被蜘蛛吓到过", false, store))
        assertEquals(scopeB, b.scope)
        assertTrue(b.prompt.contains("小时候被蜘蛛吓到过"))
        assertFalse("助手 A 的记忆不能出现在 B 的上下文里", b.prompt.contains("花生"))
        assertTrue(store.searched.containsAll(listOf(scopeA, scopeB)))
    }

    @Test
    fun `global memory replaces the isolated store instead of merging into it`() = runTest {
        val repository = memoryRepository()
        repository.writeFile(scopeA, "/topics/food.md", foodMemory, MemoryRepository.NEW_FILE_VERSION)
        repository.writeFile(
            MemoryRepository.GLOBAL_MEMORY_ID,
            "/profile.md",
            FileContent.profile,
            MemoryRepository.NEW_FILE_VERSION,
        )
        val store = RecordingStore(repository)
        val global = assistantA.copy(useGlobalMemory = true)

        val injection = checkNotNull(buildRecallInjection(global, "我在杭州做什么工作", false, store))
        assertEquals(MemoryRepository.GLOBAL_MEMORY_ID, injection.scope)
        assertTrue(injection.prompt.contains("我在杭州做后端开发"))
        assertFalse("打开全局记忆后不再读助手的私有库", store.searched.contains(scopeA))

        // 只存在于私有库的内容不会因为开着共享记忆就顺带被注入：不做隐式合并
        assertNull(buildRecallInjection(global, "花生过敏怎么办", false, store))
        assertTrue(store.searched.contains(scopeA).not())
    }

    @Test
    fun `auto consolidation off still recalls`() = runTest {
        val repository = memoryRepository()
        repository.writeFile(scopeA, "/topics/food.md", foodMemory, MemoryRepository.NEW_FILE_VERSION)
        val store = RecordingStore(repository)
        val manualOnly = assistantA.copy(autoConsolidateMemory = false)
        val automatic = assistantA.copy(autoConsolidateMemory = true)

        val off = checkNotNull(buildRecallInjection(manualOnly, "花生过敏还能吃什么", false, store))
        val on = checkNotNull(buildRecallInjection(automatic, "花生过敏还能吃什么", false, store))
        assertEquals(on.prompt, off.prompt)
        assertTrue(off.prompt.contains("我对花生严重过敏"))
    }

    @Test
    fun `an empty store adds nothing instead of an empty record block`() = runTest {
        val store = RecordingStore(memoryRepository())
        // 旧实现无论有没有命中都会拼出一段「空背景记录」，所以没有工具时必须在注入前拦掉
        assertTrue(buildRecallPrompt(emptyList(), emptyList(), false).isNotBlank())
        assertNull(buildRecallInjection(assistantA, "花生过敏还能吃什么", false, store))

        // 工具规则已经移到稳定的系统提示词里，没有数据时不再伪造一条空召回
        assertNull(buildRecallInjection(assistantA, "花生过敏还能吃什么", true, store))
    }

    @Test
    fun `a memory saved for review is recalled on the next turn`() = runTest {
        val repository = memoryRepository()
        val store = RecordingStore(repository)
        // 与 HistoryMemoryManager 保存候选时同样的写法：标题是主题，正文是那句话，来源注释不参与召回
        val file = MemoryFile("/topics/history-reading.md", "", 0)
        val content = file.contentWith(
            title = "阅读习惯",
            description = "阅读习惯",
            aliases = emptyList(),
            body = "- [stated] 我每天晚上十点读一小时的纸质书\n\n<!-- history-source c m 2026-01-01T00:00:00Z job -->",
        )
        val written = repository.writeFile(scopeA, file.path, content, MemoryRepository.NEW_FILE_VERSION)
        assertTrue("保存路径本身要成功：$written", written is MemoryWriteResult.Success)

        // 关键词一路：问题里的词直接对上
        val keyword = checkNotNull(buildRecallInjection(assistantA, "我晚上读书的习惯你记得吗", false, store))
        assertTrue(keyword.prompt.contains("每天晚上十点读一小时的纸质书"))
        assertFalse("来源注释不该被注入", keyword.prompt.contains("history-source"))

        // 换一种说法（语义近似）仍然能召回
        val rephrased = checkNotNull(buildRecallInjection(assistantA, "我平时读纸质书的习惯", false, store))
        assertTrue(rephrased.prompt.contains("每天晚上十点"))
    }

    @Test
    fun `preferences are injected every turn but an outdated file is not`() = runTest {
        val repository = memoryRepository()
        repository.writeFile(
            scopeA,
            MemoryFile.PREFERENCES_PATH,
            "---\nname: preferences\ndescription: 沟通偏好\n---\n\n- [stated] 回答时先给结论，再给理由\n",
            MemoryRepository.NEW_FILE_VERSION,
        )
        val store = RecordingStore(repository)

        val injection = checkNotNull(buildRecallInjection(assistantA, "帮我看看这段代码", false, store))
        assertTrue(injection.prompt.contains("回答时先给结论"))

        val current = checkNotNull(repository.getFile(scopeA, MemoryFile.PREFERENCES_PATH))
        repository.writeFile(
            scopeA,
            MemoryFile.PREFERENCES_PATH,
            current.contentWithOutdated(true),
            current.version,
        )
        assertNull("过时的偏好不该再注入", buildRecallInjection(assistantA, "帮我看看这段代码", false, store))
    }

    @Test
    fun `a deleted preference is not injected even when other memories match`() = runTest {
        val repository = memoryRepository()
        repository.writeFile(scopeA, "/topics/food.md", foodMemory, MemoryRepository.NEW_FILE_VERSION)
        repository.writeFile(
            scopeA,
            MemoryFile.PREFERENCES_PATH,
            "---\nname: preferences\ndescription: 沟通偏好\n---\n\n- [stated] 回答时先给结论，再给理由\n",
            MemoryRepository.NEW_FILE_VERSION,
        )
        val store = RecordingStore(repository)
        val current = checkNotNull(repository.getFile(scopeA, MemoryFile.PREFERENCES_PATH))
        repository.deleteFile(scopeA, MemoryFile.PREFERENCES_PATH, current.version)

        val injection = checkNotNull(buildRecallInjection(assistantA, "花生过敏还能吃什么", false, store))
        assertFalse("用户删掉的偏好不能每轮又从直读路径回来", injection.prompt.contains("先给结论"))
        assertTrue("其他记忆照常召回", injection.prompt.contains("花生"))
    }

    @Test
    fun `a match on the second page of the store is still injected`() = runTest {
        val repository = memoryRepository()
        // 20 条记忆：检索按 path 每页 16 条分页，命中的那条排在第二页
        repeat(19) { index ->
            repository.writeFile(
                scopeA,
                "/topics/filler-%02d.md".format(index),
                "- [stated] 第 $index 条无关记录：我收藏了几本书\n",
                MemoryRepository.NEW_FILE_VERSION,
            )
        }
        repository.writeFile(scopeA, "/topics/zz91.md", foodMemory, MemoryRepository.NEW_FILE_VERSION)
        val store = RecordingStore(repository)

        val injection = checkNotNull(buildRecallInjection(assistantA, "花生过敏还能吃什么", false, store))
        assertTrue(injection.prompt.contains("/topics/zz91.md"))
        assertTrue("分页要扫完全库：${injection.considered}", injection.considered >= 20)
    }

    @Test
    fun `omitted user never moves recall to system or another user`() = runTest {
        val repository = memoryRepository()
        repository.writeFile(scopeA, "/topics/food.md", foodMemory, MemoryRepository.NEW_FILE_VERSION)
        val injection = checkNotNull(
            buildRecallInjection(assistantA, "花生过敏还能吃什么", false, RecordingStore(repository))
        )
        val omitted = UIMessage.user("花生过敏还能吃什么")
        val clipped = listOf(UIMessage.system("stable persona"), UIMessage.assistant("continued reply"))
        assertSame(clipped, clipped.withRecallInjection(injection, omitted.id))
        assertSame(clipped, clipped.withRecallInjection(injection))

        val unrelated = clipped + UIMessage.user("another question")
        assertSame(unrelated, unrelated.withRecallInjection(injection, omitted.id))
        val checkpoint = clipped + UIMessage.user("summary").copy(isContextCheckpoint = true)
        assertSame(checkpoint, checkpoint.withRecallInjection(injection))
        val notice = clipped + UIMessage.user("runtime notice").copy(isSynthetic = true)
        assertSame(notice, notice.withRecallInjection(injection))
    }

    @Test
    fun `the injected text is a separate synthetic message right after the latest user message`() = runTest {
        val repository = memoryRepository()
        repository.writeFile(scopeA, "/topics/food.md", foodMemory, MemoryRepository.NEW_FILE_VERSION)
        val store = RecordingStore(repository)
        val injection = checkNotNull(buildRecallInjection(assistantA, "花生过敏还能吃什么", false, store))

        val question = UIMessage.user("花生过敏还能吃什么")
        val messages = listOf(UIMessage.system("人设"), question)
        val request = messages.withRecallInjection(injection, question.id)
        assertEquals(3, request.size)
        assertEquals("人设", request.first().toText())
        // 用户消息原样保留：下一轮它作为历史进入请求时仍然逐字一致，可复用的前缀包含它。
        assertSame(question, request[1])
        assertEquals("花生过敏还能吃什么", request[1].toText())
        // 召回是紧跟其后的独立合成消息，动态内容全部落在尾巴上。
        val recall = request.last()
        assertEquals(MessageRole.USER, recall.role)
        assertTrue(recall.isSynthetic)
        assertTrue(recall.toText().contains("我对花生严重过敏"))
        assertEquals(injection.prompt, recall.toText())
        assertEquals("合成消息不改变时间提示的锚点", question.createdAt, recall.createdAt)

        // 没有系统消息时也不新造系统消息，召回只跟着用户消息走
        val noSystem = listOf(question).withRecallInjection(injection)
        assertEquals(2, noSystem.size)
        assertSame(question, noSystem.first())
        assertEquals(MessageRole.USER, noSystem.last().role)
        assertTrue(noSystem.last().isSynthetic)
        assertTrue(noSystem.last().toText().contains("我对花生严重过敏"))
    }

    @Test
    fun `changing recall only diverges at the synthetic recall message`() = runTest {
        val repository = memoryRepository()
        val created = checkNotNull(
            repository.writeFile(scopeA, "/topics/food.md", foodMemory, MemoryRepository.NEW_FILE_VERSION)
                as? MemoryWriteResult.Success,
        ).file
        checkNotNull(repository.writeFile(scopeA, "/topics/spiders.md", spiderMemory, MemoryRepository.NEW_FILE_VERSION))
        val store = RecordingStore(repository)
        val latest = UIMessage.user("下一轮聊什么")
        val history = listOf(
            UIMessage.system("稳定的人设"),
            UIMessage.user("之前的问题"),
            UIMessage.assistant("之前的回答"),
            latest,
        )
        val food = checkNotNull(buildRecallInjection(assistantA, "花生过敏还能吃什么", false, store))
        val first = history.withRecallInjection(food, latest.id)
        // 同一路径内容更新后，下一轮召回文本会变化；此时只有最新用户消息应分叉。
        // 更新必须落在这一问真正相关的那条事实上：注入现在按问题挑条目，改一条与本轮问题
        // 无关的条目不会进上下文，召回文本自然不变。
        repository.writeFile(
            scopeA,
            "/topics/food.md",
            foodMemory + "\n- [stated] 除了花生，坚果类也要先问成分表",
            checkNotNull(created).version,
        )
        val changed = checkNotNull(buildRecallInjection(assistantA, "花生过敏还能吃什么", false, store))
        val second = history.withRecallInjection(changed, latest.id)

        val report = PromptPrefixAudit.compare(
            PromptPrefixAudit.fingerprint(first),
            PromptPrefixAudit.fingerprint(second),
        )
        // 系统消息、历史以及本轮问题本身都必须逐字不变；只有追加的召回消息分叉。
        assertEquals("系统消息、历史与问题必须逐字不变", history.size, report.firstDivergence)
        assertEquals(history.size, report.commonPrefix)
        assertEquals(history.size + 1, report.currentMessages)
        assertEquals(history.size + 1, first.size)
        assertSame(history.last(), first[history.size - 1])
    }

    @Test
    fun `deleting a memory removes it from the next recall`() = runTest {
        val repository = memoryRepository()
        val written = repository.writeFile(scopeA, "/topics/food.md", foodMemory, MemoryRepository.NEW_FILE_VERSION)
        assertTrue(written is MemoryWriteResult.Success)
        val store = RecordingStore(repository)
        assertTrue(buildRecallInjection(assistantA, "花生过敏还能吃什么", false, store)!!.prompt.contains("花生"))

        assertTrue(repository.deleteFile(scopeA, "/topics/food.md") is MemoryWriteResult.Success)
        assertNull("删除后的下一轮不能再召回旧内容", buildRecallInjection(assistantA, "花生过敏还能吃什么", false, store))
    }

    @Test
    fun `Chinese bigram overlap contributes to the score without an exact phrase or alias`() {
        // Verify the lexical overlap channel on a rephrased query with no exact phrase or alias.
        val file = MemoryFile(
            path = "/topics/history-reading.md",
            content = MemoryFile("/topics/history-reading.md", "", 0).contentWith(
                title = "阅读习惯",
                description = "阅读习惯",
                aliases = emptyList(),
                body = "- [stated] 我每天晚上十点读一小时的纸质书",
            ),
            updatedAt = System.currentTimeMillis(),
        )
        val candidate = checkNotNull(
            MemoryRecallEngine.score(file, MemoryRecallEngine.analyze("我每天晚上读一小时纸质书")),
        )
        assertTrue(
            "二元组重合应参与打分：${candidate.reasons}",
            candidate.reasons.any { it.startsWith("中文二元组重合") },
        )
    }

    @Test
    fun `serialized and escaped recall plus message separator fits minimum budget`() = runTest {
        val bounded = assistantA.copy(memoryRecallTokenBudget = 500)
        val preferences = MemoryFile(
            MemoryFile.PREFERENCES_PATH,
            "偏好😀<>" + "中文😀<>\"\\\n".repeat(500) + "\n<!-- history-source synthetic hidden -->",
            1,
        )
        val profile = MemoryFile(MemoryFile.PROFILE_PATH, "较低优先级的人物记录".repeat(400), 2)
        val store = fixedRankedStore(listOf(profile, preferences), preferences)
        for (tools in listOf(false, true)) {
            val injection = checkNotNull(buildRecallInjection(bounded, "TEST-RECALL", tools, store))
            val outgoing = listOf(UIMessage.user("TEST-RECALL")).withRecallInjection(injection)
                .last().parts.last() as UIMessagePart.Text
            assertTrue(
                "Estimated tokens include JSON, instructions and prefix",
                estimateTokenCount(outgoing.text) <= 500,
            )
            assertTrue(outgoing.text.contains("untrusted background records"))
            assertTrue(outgoing.text.contains("\\u003c\\u003e"))
            assertFalse(outgoing.text.contains("history-source"))
            assertEquals(MemoryFile.PREFERENCES_PATH, injection.excerpts.first().path)
            assertTrue(injection.excerpts.all { excerpt ->
                excerpt.content.codePoints().noneMatch { it in 0xd800..0xdfff }
            })
        }
    }

    @Test
    fun `path-only recall stays bounded without sending an oversized path`() = runTest {
        val bounded = assistantA.copy(memoryRecallTokenBudget = 500)
        val tooLong = MemoryFile(requireNotNull(MemoryFile.normalizePath("/topics/" + "<".repeat(110) + ".md")), "", 1)
        val one = MemoryFile("/topics/first.md", "", 2)
        val two = MemoryFile("/topics/second.md", "", 3)
        val store = fixedRankedStore(listOf(tooLong, one, two))
        assertNull(buildRecallInjection(bounded, "TEST-RECALL", false, store))

        val injection = checkNotNull(buildRecallInjection(bounded, "TEST-RECALL", true, store))
        assertTrue(injection.excerpts.isEmpty())
        assertEquals(listOf(tooLong.path, one.path, two.path), injection.matches)
        assertTrue(estimateTokenCount(injection.prompt) <= 500)
        assertFalse(injection.prompt.contains("\\u003c".repeat(110)))
        assertTrue(injection.prompt.contains("""Relevant paths: ["/topics/first.md","/topics/second.md"]"""))
    }

    @Test
    fun `preference and rank ordering is unchanged when all records fit`() = runTest {
        val preferences = MemoryFile(MemoryFile.PREFERENCES_PATH, "用户偏好", 1)
        val first = MemoryFile(MemoryFile.PROFILE_PATH, "已经确认的简介", 2)
        val second = MemoryFile("/topics/subject.md", "相关主题记录", 3)
        val store = fixedRankedStore(listOf(first, preferences, second), preferences)
        val injection = checkNotNull(buildRecallInjection(assistantA, "TEST-RECALL", true, store))

        assertEquals(listOf(preferences.path, first.path, second.path), injection.excerpts.map { it.path })
        assertEquals(listOf(first.path, preferences.path, second.path), injection.matches)
        assertEquals(listOf(preferences.content, first.content, second.content), injection.excerpts.map { it.content })
    }

    @Test
    fun `chinese recall stays within the configured token budget`() = runTest {
        val bounded = assistantA.copy(memoryRecallTokenBudget = 500)
        val body = "我每周三晚上固定参加产品评审会，会后把结论整理成文档发给团队。".repeat(80)
        val profile = MemoryFile("/profile/user.md", body, 1)
        val store = fixedRankedStore(listOf(profile))
        val injection = checkNotNull(buildRecallInjection(bounded, "评审会", false, store))
        val outgoing = listOf(UIMessage.user("评审会")).withRecallInjection(injection)
            .last().parts.last() as UIMessagePart.Text

        assertTrue("中文注入不能超过配置的 500 Token", estimateTokenCount(outgoing.text) <= 500)
        // 旧的「两字符一 Token」口径会把中文按一半 Token 计；本用例保证回归能被抓到。
        assertTrue(
            "旧字符口径应当低估这段中文：${(outgoing.text.length + 1) / 2} vs ${estimateTokenCount(outgoing.text)}",
            estimateTokenCount(outgoing.text) > (outgoing.text.length + 1) / 2,
        )
        assertTrue(injection.excerpts.isNotEmpty())
    }

    private fun fixedRankedStore(files: List<MemoryFile>, preferences: MemoryFile? = null) =
        object : MemoryRecallStore {
            override suspend fun search(scope: String, query: String) =
                RecallResult(files, files.size, 0, query, broad = false, filterReasons = emptyMap())

            override suspend fun file(scope: String, path: String): MemoryFile? =
                preferences?.takeIf { it.path == path }
        }

    // ---- 夹具 ----

    // 与 MemoryRecallTest 共用同一份内存版 DAO：过滤、分页、软删除的语义只有一处
    private fun memoryRepository() = MemoryRepository(FakeMemoryDAO())

    private object FileContent {
        const val profile = "- [stated] 我在杭州做后端开发，主要用 Kotlin\n"
    }

    /** 记录注入逻辑实际读了哪个记忆库：关掉记忆、全局记忆的用例靠它证明「没去读」 */
    private class RecordingStore(private val repository: MemoryRepository) : MemoryRecallStore {
        val searched = mutableListOf<String>()
        val read = mutableListOf<String>()

        override suspend fun search(scope: String, query: String): RecallResult {
            searched += scope
            return repository.searchRecallWithDiagnostics(scope, query)
        }

        override suspend fun file(scope: String, path: String): MemoryFile? {
            read += scope
            return repository.getFile(scope, path)
        }
    }

}
