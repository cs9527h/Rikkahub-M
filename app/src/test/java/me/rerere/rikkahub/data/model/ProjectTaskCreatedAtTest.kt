package me.rerere.rikkahub.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 锁定 3.0 项目任务板 `upsert` 的创建时间语义（对应修复 ab0583401）：
 *
 * 1. 调用方显式给了 createdAt（>0）时，首次写入必须原样保留，不能被 now 覆盖；
 * 2. 调用方没给（0，默认值）时才回落到 now；
 * 3. 二次 upsert 永远保留已存任务的 createdAt，即使调用方传了别的值。
 */
class ProjectTaskCreatedAtTest {
    @Test
    fun `explicit creation time survives first upsert`() {
        val board = ProjectTaskBoard().upsert(
            ProjectTask(id = "t1", title = "写规格", createdAt = 10L),
            now = 20L,
        )
        val stored = board.tasks.single()
        assertEquals(10L, stored.createdAt)
        assertEquals(20L, stored.updatedAt)
    }

    @Test
    fun `missing creation time falls back to now`() {
        val board = ProjectTaskBoard().upsert(
            ProjectTask(id = "t1", title = "写规格"),
            now = 20L,
        )
        val stored = board.tasks.single()
        assertEquals(20L, stored.createdAt)
        assertEquals(20L, stored.updatedAt)
    }

    @Test
    fun `second upsert never rewrites the stored creation time`() {
        val board = ProjectTaskBoard().upsert(
            ProjectTask(id = "t1", title = "写规格", createdAt = 10L),
            now = 20L,
        )
        val edited = board.upsert(
            ProjectTask(id = "t1", title = "写验收", createdAt = 99L),
            now = 30L,
        )
        val stored = edited.tasks.single()
        assertEquals("写验收", stored.title)
        assertEquals(10L, stored.createdAt)
        assertEquals(30L, stored.updatedAt)
    }
}
