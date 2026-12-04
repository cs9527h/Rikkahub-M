package me.rerere.rikkahub.data.ai.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-035：追加记忆前的冲突检查。
 *
 * 目标是「宁可漏报也不误报」：普通的不同偏好不能拦，只有肯定/否定相反、数字不同或近乎同文才拦。
 */
class MemoryConflictDetectorTest {

    @Test
    fun `完全相同的条目不算冲突`() {
        val existing = """
            # 饮食
            - [stated] 用户喜欢咖啡
        """.trimIndent()
        assertTrue(MemoryConflictDetector.findConflicts("- [stated] 用户喜欢咖啡", existing).isEmpty())
    }

    @Test
    fun `肯定与否定相反会被拦下`() {
        val conflicts = MemoryConflictDetector.findConflicts(
            incoming = "- [stated] 用户不喜欢咖啡",
            existingBody = "- [stated] 用户喜欢咖啡",
        )
        assertEquals(1, conflicts.size)
        assertTrue(conflicts.single().reason.contains("否定"))
    }

    @Test
    fun `同一件事的数字不同会被拦下`() {
        val conflicts = MemoryConflictDetector.findConflicts(
            incoming = "- [stated] 每月预算 800 元",
            existingBody = "- [stated] 每月预算 500 元",
        )
        assertEquals(1, conflicts.size)
        assertTrue(conflicts.single().reason.contains("数字"))
    }

    @Test
    fun `不同的偏好不会被误判`() {
        assertTrue(
            MemoryConflictDetector.findConflicts(
                incoming = "- [stated] 用户喜欢茶",
                existingBody = "- [stated] 用户喜欢咖啡",
            ).isEmpty()
        )
    }

    @Test
    fun `无关条目不会被误判`() {
        val existing = """
            ## 工作
            - [stated] 用户在杭州工作
            - [stated] 每周三开例会
        """.trimIndent()
        assertTrue(MemoryConflictDetector.findConflicts("- [stated] 用户养了一只猫", existing).isEmpty())
    }

    @Test
    fun `英文否定也会被识别`() {
        val conflicts = MemoryConflictDetector.findConflicts(
            incoming = "- [stated] User prefers dark mode",
            existingBody = "- [stated] User does not prefer dark mode",
        )
        assertEquals(1, conflicts.size)
    }

    @Test
    fun `标题与注释不参与比较`() {
        val existing = """
            # 用户喜欢咖啡
            <!-- history-source 00000000-0000-0000-0000-000000000000 00000000-0000-0000-0000-000000000000 2026-01-01 -->
            - [stated] 用户在杭州工作
        """.trimIndent()
        assertTrue(MemoryConflictDetector.findConflicts("- [stated] 用户在上海工作", existing).isEmpty())
    }

    @Test
    fun `最多返回五条冲突`() {
        val existing = (1..10).joinToString("\n") { "- [stated] 项目预算 $it 万元" }
        val conflicts = MemoryConflictDetector.findConflicts("- [stated] 项目预算 99 万元", existing)
        assertTrue(conflicts.size <= 5)
    }

    @Test
    fun `列表符号与 stated 标记不影响判断`() {
        val conflicts = MemoryConflictDetector.findConflicts(
            incoming = "* 用户不喜欢跑步",
            existingBody = "1. [stated] 用户喜欢跑步",
        )
        assertEquals(1, conflicts.size)
    }
    // RM-034：重复条目直接拦下，不做有损合并。

    @Test
    fun `重复条目按规范化文本判定`() {
        val existing = """
            # 饮食
            - [stated] 用户喜欢咖啡
        """.trimIndent()
        val duplicates = MemoryConflictDetector.findDuplicates("1. 用户喜欢咖啡！", existing)
        assertEquals(1, duplicates.size)
        assertEquals("用户喜欢咖啡", duplicates.single().existing)
        assertEquals("用户喜欢咖啡！", duplicates.single().incoming)
    }

    @Test
    fun `不同条目不算重复`() {
        val duplicates = MemoryConflictDetector.findDuplicates(
            incoming = "- [stated] 用户喜欢茶",
            existingBody = "- [stated] 用户喜欢咖啡",
        )
        assertTrue(duplicates.isEmpty())
    }

    @Test
    fun `过短的条目不做重复判定`() {
        assertTrue(MemoryConflictDetector.findDuplicates("ok", "- ok").isEmpty())
    }

    @Test
    fun `多行内容只报实际重复的条目`() {
        val existing = (1..3).joinToString("\n") { "- [stated] 事实 $it" }
        val duplicates = MemoryConflictDetector.findDuplicates(
            incoming = "- [stated] 事实 2\n- [stated] 新事实",
            existingBody = existing,
        )
        assertEquals(1, duplicates.size)
        assertEquals("事实 2", duplicates.single().existing)
    }

    @Test
    fun `decimal sign percentage and time changes are conflicts rather than duplicates`() {
        for ((previous, current) in listOf(
            "校准偏移为1.5毫米" to "校准偏移为15毫米",
            "仓库温度保持在-５度" to "仓库温度保持在5度",
            "批次废品率为2%" to "批次废品率为2",
            "夜班巡查在九点开始" to "夜班巡查在十点开始",
        )) {
            assertTrue(MemoryConflictDetector.findDuplicates(current, previous).isEmpty())
            assertEquals(current, MemoryConflictDetector.findConflicts(current, previous).single().incoming)
        }
        assertEquals(1, MemoryConflictDetector.findDuplicates("夜班巡查在９点开始", "夜班巡查在九点开始").size)
    }

}
