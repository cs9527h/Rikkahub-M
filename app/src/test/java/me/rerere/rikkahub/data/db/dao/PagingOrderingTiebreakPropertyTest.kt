package me.rerere.rikkahub.data.db.dao

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 唯一主键平局打破的行为属性测试（纯 JVM，不依赖 Room/SQLite）。
 *
 * 背景：offset 分页（LIMIT/OFFSET）在 ORDER BY 只有非唯一时间列时，同时间戳多行的顺序不确定，
 * 跨页就会出现重复或遗漏。本测试用与 DAO SQL 等价的两级排序比较器（`create_at DESC, id DESC`）
 * 验证：当多行 `createdAt` 相同，补上天 id 平局打破后——
 *  1. 逐页取数覆盖全量、无重复、无遗漏；
 *  2. 排序在多次遍历 / 打乱后保持确定一致。
 *
 * SQL 文本本身由 [PagingOrderingStabilityTest] 在源码层守住；真实 Room 分页行为仍由
 * 仪器化用例（`FullMigrationMatrixTest` 等）在设备 / CI 覆盖。
 */
class PagingOrderingTiebreakPropertyTest {

    private data class Row(val id: String, val createdAt: Long)

    /** 与 DAO 分页 SQL 等价：先按时间倒序，时间相同再按主键倒序。 */
    private val tiebreakComparator =
        compareByDescending<Row> { it.createdAt }.thenByDescending { it.id }

    @Test
    fun offsetPagesCoverEveryRowExactlyOnceWhenTimestampsTie() {
        // 故意构造多组相同 createdAt：1 条 ts=3、2 条 ts=2、2 条 ts=1、1 条 ts=3。
        val rows = listOf(
            Row("c", 1700000003),
            Row("a", 1700000001),
            Row("d", 1700000002),
            Row("b", 1700000001),
            Row("e", 1700000002),
            Row("f", 1700000003),
        )
        val pageSize = 2

        val ordered = rows.sortedWith(tiebreakComparator)
        val collected = mutableListOf<Row>()
        var offset = 0
        while (offset < ordered.size) {
            collected += ordered.drop(offset).take(pageSize)
            offset += pageSize
        }

        // 覆盖条数 == 原始条数（不丢行）
        assertEquals(rows.size, collected.size)
        // id 集合一致（不遗漏任何一行）
        assertEquals(rows.map { it.id }.toSet(), collected.map { it.id }.toSet())
        // 无重复 id（同一行不会出现在两页）
        assertEquals(collected.size, collected.map { it.id }.distinct().size)
    }

    @Test
    fun orderIsDeterministicAcrossRepeatedPasses() {
        val rows = List(20) { Row("id-$it", (it % 5).toLong()) }

        val firstPass = rows.sortedWith(tiebreakComparator).map { it.id }
        val secondPass = rows.shuffled().sortedWith(tiebreakComparator).map { it.id }

        // 两次遍历得到完全相同的顺序（平局键下结果确定，不随输入顺序漂移）
        assertEquals(firstPass, secondPass)
    }
}
