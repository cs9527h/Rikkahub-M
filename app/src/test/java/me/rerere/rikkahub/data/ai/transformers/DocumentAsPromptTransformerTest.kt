package me.rerere.rikkahub.data.ai.transformers

import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * RM-030 附件注入的边界：顺序、重复、单份与总预算、截断安全。
 *
 * 这里只测纯函数 [buildDocumentPrompts]，不碰 `Uri`、不读文件——真实文件读取仍在 transformer 里，
 * 由模拟器上的聊天流程覆盖。
 */
class DocumentAsPromptTransformerTest {

    private fun document(name: String, url: String = "file:///upload/$name") =
        UIMessagePart.Document(url = url, fileName = name, mime = "text/plain")

    private fun payload(name: String, content: String, url: String = "file:///upload/$name") =
        DocumentPayload(document = document(name, url), content = content, workspacePath = "/upload/$name")

    @Test
    fun `多个附件保持用户选择的顺序`() {
        val prompts = buildDocumentPrompts(
            listOf(
                payload("first.txt", "第一份内容"),
                payload("second.txt", "第二份内容"),
                payload("third.txt", "第三份内容"),
            )
        )

        assertEquals(3, prompts.size)
        assertEquals(
            "旧实现逐个 add(0) 会整体倒序",
            listOf("first.txt", "second.txt", "third.txt"),
            prompts.map { nameOf(it.text) },
        )
        assertEquals(
            listOf("第一份内容", "第二份内容", "第三份内容"),
            prompts.map { bodyOf(it.text) },
        )
    }

    @Test
    fun `同一个文件重复选择只展开一次`() {
        val prompts = buildDocumentPrompts(
            listOf(
                payload("same.txt", "正文"),
                payload("same.txt", "正文"),
            )
        )

        assertEquals(1, prompts.size)
        assertEquals("same.txt", nameOf(prompts.single().text))
    }

    @Test
    fun `单份超长附件按上限截断并留下说明`() {
        val content = "A".repeat(DOCUMENT_PROMPT_PER_DOCUMENT_CHARS * 2)
        val prompts = buildDocumentPrompts(listOf(payload("big.txt", content)))

        assertEquals(1, prompts.size)
        val prompt = prompts.single().text
        assertTrue("应包含截断说明", prompt.contains("已按提示词预算截断"))
        assertTrue("正文应被截短", prompt.length < content.length)
        assertTrue(
            "单份展开不应超过上限太多（实际 ${prompt.length}）",
            prompt.length <= DOCUMENT_PROMPT_PER_DOCUMENT_CHARS + 400,
        )
        assertTrue(
            "有 workspace 路径时应提示用工具读原文",
            prompt.contains("workspace 工具"),
        )
    }

    @Test
    fun `多份附件合计不超过总预算`() {
        val prompts = buildDocumentPrompts(
            listOf(
                payload("a.txt", "A".repeat(30_000)),
                payload("b.txt", "B".repeat(30_000)),
                payload("c.txt", "C".repeat(30_000)),
            )
        )

        val total = prompts.sumOf { it.text.length }
        assertTrue("合计 $total 应受总预算约束", total <= DOCUMENT_PROMPT_TOTAL_CHARS + 400)
        assertEquals(
            "预算按附件顺序分配，前两份先拿到额度",
            listOf("a.txt", "b.txt"),
            prompts.mapNotNull { runCatching { nameOf(it.text) }.getOrNull() },
        )
        assertTrue("预算耗尽后应说明未展开数量", prompts.any { it.text.contains("未展开") })
    }

    @Test
    fun `截断不会切开代理对`() {
        // 每个 emoji 占两个 UTF-16 单元；让正文长度远超上限，切点必然落在某一对中间。
        val content = "😀".repeat(DOCUMENT_PROMPT_PER_DOCUMENT_CHARS)
        val prompts = buildDocumentPrompts(listOf(payload("emoji.txt", content)))

        val body = bodyOf(prompts.single().text)
        val lastChar = body.trimEnd().lastOrNull()
        assertFalse("末尾不应留下半个代理对", lastChar?.isHighSurrogate() == true)
        assertFalse("也不应留下孤立的低代理", lastChar?.isLowSurrogate() == true)
    }

    @Test
    fun `没有附件时不产生任何注入片段`() {
        assertTrue(buildDocumentPrompts(emptyList()).isEmpty())
    }

    @Test
    fun `解析结果缓存命中后不再重复解析`() {
        val file = File.createTempFile("doc-cache-hit", ".txt").apply {
            writeText("第一版正文")
            deleteOnExit()
        }
        val cache = DocumentTextCache(maxEntries = 4, maxChars = 1_000)

        assertNull("第一次还没有缓存", cache.get(file))
        cache.put(file, "解析结果")
        assertEquals("第二次应直接命中", "解析结果", cache.get(file))
    }

    @Test
    fun `文件被覆盖后缓存失效`() {
        val file = File.createTempFile("doc-cache-stale", ".txt").apply { deleteOnExit() }
        file.writeText("短")
        val cache = DocumentTextCache(maxEntries = 4, maxChars = 1_000)
        cache.put(file, "旧结果")

        file.writeText("这次写得更长一些")

        assertNull("长度变化后不应再返回旧正文", cache.get(file))
    }

    @Test
    fun `超过条目上限时淘汰最久未用的一条`() {
        val files = (1..3).map {
            File.createTempFile("doc-cache-$it", ".txt").apply {
                writeText("内容$it")
                deleteOnExit()
            }
        }
        val cache = DocumentTextCache(maxEntries = 2, maxChars = 10_000)

        cache.put(files[0], "A")
        cache.put(files[1], "B")
        assertEquals("B", cache.get(files[1]))
        cache.put(files[2], "C")

        assertNull("最久未访问的 A 应被淘汰", cache.get(files[0]))
        assertEquals("B", cache.get(files[1]))
        assertEquals("C", cache.get(files[2]))
    }

    @Test
    fun `单条超过字符上限的正文不进入缓存`() {
        val file = File.createTempFile("doc-cache-huge", ".txt").apply {
            writeText("x")
            deleteOnExit()
        }
        val cache = DocumentTextCache(maxEntries = 4, maxChars = 100)

        cache.put(file, "y".repeat(200))

        assertNull(cache.get(file))
    }

    private fun nameOf(prompt: String): String =
        Regex("""<UploadFile name="([^"]+)"""").find(prompt)?.groupValues?.get(1)
            ?: error("prompt 里没有文件名: $prompt")

    private fun bodyOf(prompt: String): String {
        val start = prompt.indexOf("```\n")
        require(start >= 0) { "prompt 里没有正文围栏: $prompt" }
        val end = prompt.lastIndexOf("```")
        return prompt.substring(start + 4, end).trim()
    }
}
