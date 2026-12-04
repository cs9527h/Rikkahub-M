package me.rerere.rikkahub.data.ai.tools

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.memory.MemoryValueGate
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-032：后台自动整理写入记忆库时，噪声被工具层挡住；用户明确要求写的聊天路径不受影响。
 *
 * 两个工具集用同一个 [MemoryRepository]，区别只在 `valueGate`：
 * 自动整理（[MemoryConsolidator] 那侧）传 [MemoryValueGate]，聊天里用户让写时不传。
 */
class MemoryValueGateToolTest {
    private val repository = MemoryRepository(FakeMemoryDAO())
    private val gated = buildMemoryTools(repository, "auto", valueGate = MemoryValueGate).associateBy { it.name }
    private val chat = buildMemoryTools(repository, "chat").associateBy { it.name }

    private suspend fun call(
        tools: Map<String, me.rerere.ai.core.Tool>,
        name: String,
        args: JsonObjectBuilder.() -> Unit,
    ): JsonObject {
        val output = tools.getValue(name).execute(buildJsonObject(args))
        return Json.parseToJsonElement((output.single() as UIMessagePart.Text).text).jsonObject
    }

    private fun JsonObject.string(key: String) = this[key]?.jsonPrimitive?.content

    @Test
    fun `auto consolidation refuses to append small talk`() = runBlocking {
        call(gated, MemoryToolNames.WRITE) {
            put("path", "/topics/chat.md")
            put("content", "- [stated] 我不吃香菜，点外卖时要注意\n")
            put("if_version", "new")
        }
        val version = repository.getFile("auto", "/topics/chat.md")!!.version

        val skipped = call(gated, MemoryToolNames.APPEND) {
            put("path", "/topics/chat.md")
            put("content", "- [stated] 谢谢，辛苦你了")
            put("if_version", version)
        }
        assertEquals("skipped", skipped.string("status"))
        assertNotNull(skipped.string("message"))
        assertNull("跳过的写入不能报告成改动过的路径", skipped.string("version"))
        assertEquals(
            "- [stated] 我不吃香菜，点外卖时要注意\n",
            repository.getFile("auto", "/topics/chat.md")?.content,
        )
    }

    @Test
    fun `auto consolidation still appends durable facts`() = runBlocking {
        call(gated, MemoryToolNames.WRITE) {
            put("path", "/topics/chat.md")
            put("content", "- [stated] 我不吃香菜，点外卖时要注意\n")
            put("if_version", "new")
        }
        val version = repository.getFile("auto", "/topics/chat.md")!!.version

        val appended = call(gated, MemoryToolNames.APPEND) {
            put("path", "/topics/chat.md")
            put("content", "- [stated] 我每周三晚上去上陶艺课")
            put("if_version", version)
        }
        assertNull(appended["error"])
        assertEquals("/topics/chat.md", appended.string("path"))
        assertTrue(
            repository.getFile("auto", "/topics/chat.md")!!.body.contains("我每周三晚上去上陶艺课"),
        )
    }

    @Test
    fun `auto consolidation refuses to create a file that is entirely noise`() = runBlocking {
        val skipped = call(gated, MemoryToolNames.WRITE) {
            put("path", "/topics/noise.md")
            put("content", "- [stated] 帮我查一下明天的天气怎么样\n- [stated] 谢谢，辛苦你了\n")
            put("if_version", "new")
        }
        assertEquals("skipped", skipped.string("status"))
        assertNull(repository.getFile("auto", "/topics/noise.md"))
    }

    @Test
    fun `auto consolidation still writes a file with one durable fact`() = runBlocking {
        val written = call(gated, MemoryToolNames.WRITE) {
            put("path", "/topics/mixed.md")
            put("content", "- [stated] 我对花生严重过敏，餐厅点菜前要先确认\n- [stated] 帮我查一下附近有没有素食店\n")
            put("if_version", "new")
        }
        assertNull(written["error"])
        val saved = checkNotNull(repository.getFile("auto", "/topics/mixed.md"))
        assertTrue(saved.body.contains("我对花生严重过敏"))
        assertFalse(saved.body.contains("附近有没有素食店"))
    }

    @Test
    fun `automatic write retains metadata and a single copy of each durable fact`() = runBlocking {
        val note = "- [stated] 每周四晚上在工作室排练"
        call(gated, MemoryToolNames.WRITE) {
            put("path", "/topics/rehearsal.md")
            put("content", "---\ntitle: 排练安排\n---\n\n$note\n$note。\n")
            put("if_version", "new")
        }
        val file = checkNotNull(repository.getFile("auto", "/topics/rehearsal.md"))
        assertEquals("排练安排", file.title)
        assertEquals(note, file.body.trim())
    }

    @Test
    fun `duplicate fact is not appended twice`() = runBlocking {
        call(gated, MemoryToolNames.WRITE) {
            put("path", "/topics/chat.md")
            put("content", "- [stated] 我不吃香菜，点外卖时要注意\n")
            put("if_version", "new")
        }
        val version = repository.getFile("auto", "/topics/chat.md")!!.version

        val skipped = call(gated, MemoryToolNames.APPEND) {
            put("path", "/topics/chat.md")
            put("content", "- [stated] 我不吃香菜,点外卖时要注意。")
            put("if_version", version)
        }
        assertEquals("skipped", skipped.string("status"))
        assertEquals(
            "- [stated] 我不吃香菜，点外卖时要注意\n",
            repository.getFile("auto", "/topics/chat.md")?.content,
        )
    }

    @Test
    fun `chat path keeps writing whatever the user asked for`() = runBlocking {
        val written = call(chat, MemoryToolNames.WRITE) {
            put("path", "/topics/user-asked.md")
            put("content", "- [stated] 帮我查一下明天的天气\n")
            put("if_version", "new")
        }
        assertNull("用户明确要求写时不套自动整理的噪声判定", written["error"])
        assertNotNull(repository.getFile("chat", "/topics/user-asked.md"))
    }

    @Test
    fun `read and list paths are unchanged by the gate`() = runBlocking {
        call(gated, MemoryToolNames.WRITE) {
            put("path", "/topics/chat.md")
            put("content", "- [stated] 我不吃香菜，点外卖时要注意\n")
            put("if_version", "new")
        }
        val read = call(gated, MemoryToolNames.READ) {
            put("path", buildJsonArray { add("/topics/chat.md") })
        }
        assertEquals(1, read.getValue("files").let { (it as kotlinx.serialization.json.JsonArray).size })
        val list = call(gated, MemoryToolNames.LIST) { }
        assertNotNull(list["files"])
    }
}
