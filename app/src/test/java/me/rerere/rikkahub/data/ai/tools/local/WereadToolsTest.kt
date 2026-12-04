package me.rerere.rikkahub.data.ai.tools.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 微信读书工具的装配条件（E 组要求：未授权工具不进入模型上下文）。
 *
 * 工具定义带完整 JSON Schema，会常驻 system 前缀：没填 Key 就装配一组「一调就报 no_api_key」的工具，
 * 既白花 token，又会让模型反复试调。所以未授权时必须返回空列表。
 */
class WereadToolsTest {

    @Test
    fun `unauthorized key yields no tool definitions`() {
        assertTrue("空 Key 不应装配任何工具", buildWereadTools { "" }.isEmpty())
        assertTrue("纯空白 Key 也不应装配任何工具", buildWereadTools { "   " }.isEmpty())
    }

    @Test
    fun `authorized key yields the weread tool set`() {
        val tools = buildWereadTools { "wrk-test-key" }
        assertTrue("填了 Key 应该有工具可用", tools.isNotEmpty())
        assertTrue(
            "工具名要带 weread 前缀，避免和其他本地工具冲突：${tools.map { it.name }}",
            tools.all { it.name.startsWith("weread_") },
        )
        assertEquals("工具名不能重复", tools.size, tools.map { it.name }.toSet().size)
        assertTrue("至少要能拿书架与阅读进度", tools.map { it.name }.containsAll(listOf("weread_shelf", "weread_progress")))
    }
}
