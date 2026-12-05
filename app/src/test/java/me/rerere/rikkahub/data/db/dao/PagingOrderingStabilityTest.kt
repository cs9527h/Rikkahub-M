package me.rerere.rikkahub.data.db.dao

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 分页与裁剪排序的稳定性护栏（JVM 可验部分）。
 *
 * Room 的 offset [androidx.paging.PagingSource] 用 LIMIT/OFFSET 翻页。如果 ORDER BY 只按
 * 时间列排序、没有唯一主键做平局打破，那么同一时间戳的多行在两次分页查询之间顺序可能不同，
 * 导致同一行在两页重复出现、或某一行被跳过。会话 / 生成媒体 / 翻译历史列表都可能命中：
 * 恢复备份、批量导入、同一毫秒内连续写入都会产生相同的 `create_at`/`update_at`。
 *
 * 这里按 DAO 方法逐条守住：返回 `PagingSource` 的查询、以及
 * `DELETE ... NOT IN (SELECT id ... ORDER BY ... LIMIT ...)` 裁剪保留集的子查询，
 * ORDER BY 必须带唯一主键（`id` 或 `rowid`，可带表别名）做最后平局打破。真实数据库上的
 * 分页 / 迁移行为仍由 `FullMigrationMatrixTest` 等仪器化用例在设备上覆盖；这里不打开 Room、
 * 不连 SQLite，只在源码层防止平局打破被漏掉。
 */
class PagingOrderingStabilityTest {

    private val daoDir = File("src/main/java/me/rerere/rikkahub/data/db/dao")

    private fun source(fileName: String): String =
        File(daoDir, fileName).readText()

    /** 分页查询：DAO 文件 + 方法名 + ORDER BY 必须带的唯一主键平局打破片段。 */
    private val pagingQueries = listOf(
        listOf("ConversationDAO.kt", "getAllPaging", "id DESC"),
        listOf("ConversationDAO.kt", "getConversationsOfAssistantPaging", "id DESC"),
        listOf("ConversationDAO.kt", "getUnfiledConversationsOfAssistantPaging", "id DESC"),
        listOf("ConversationDAO.kt", "getConversationsOfFolderPaging", "id DESC"),
        listOf("ConversationDAO.kt", "searchConversationsPaging", "id DESC"),
        listOf("ConversationDAO.kt", "searchConversationsOfAssistantPaging", "id DESC"),
        listOf("ConversationDAO.kt", "getRecentConversationsOfAssistant", "id DESC"),
        listOf("GenMediaDAO.kt", "getAll", "id DESC"),
        listOf("MessageNodeDAO.kt", "getNodesOfConversationPaged", ", id ASC"),
        listOf("MediaCreationDAO.kt", "nodePagingSource", "n.rowid DESC"),
        listOf("TranslationHistoryDAO.kt", "pagingAll", "id DESC"),
    )

    /** 按 LIMIT 裁剪保留集的子查询：DAO 文件 + 方法名 + 必须出现的稳定排序片段。 */
    private val retentionQueries = listOf(
        listOf("HistoryMemoryDAO.kt", "trimTaskLogs", "ORDER BY createdAt DESC, id DESC"),
        listOf("HistoryMemoryDAO.kt", "trimUndo", "ORDER BY createdAt DESC, id DESC"),
        listOf("HistoryMemoryDAO.kt", "trimRecalls", "ORDER BY recordedAt DESC, id DESC"),
        listOf("TranslationHistoryDAO.kt", "trimTo", "ORDER BY create_at DESC, id DESC"),
    )

    /** 取出紧跟在指定 fun 声明之前的那条 @Query SQL（锚定到 fun，避免串到相邻注解）。 */
    private fun queryForMethod(source: String, method: String): String {
        val regex = Regex(
            """@Query\(([\s\S]*?)\)\s*(?:suspend\s+)?fun\s+$method\s*\("""
        )
        val body = regex.find(source)?.groupValues?.get(1)
            ?: error("未找到 $method 的 @Query 注解")
        return body
            .replace("\"\"\"", " ")
            .replace("\"", " ")
            .replace("+", " ")
    }

    @Test
    fun everyPagingQueryOrdersByUniquePrimaryKey() {
        for (entry in pagingQueries) {
            val (file, method, fragment) = entry
            val sql = queryForMethod(source(file), method)
            assertTrue(
                "$file.$method 分页查询缺少唯一主键平局打破（应含 $fragment）：$sql",
                sql.contains(fragment, ignoreCase = true),
            )
        }
    }

    @Test
    fun everyRetentionSubqueryOrdersByUniquePrimaryKey() {
        for (entry in retentionQueries) {
            val (file, method, fragment) = entry
            val sql = queryForMethod(source(file), method)
            assertTrue(
                "$file.$method 裁剪保留集缺少唯一主键平局打破（应含 $fragment）：$sql",
                sql.contains(fragment, ignoreCase = true),
            )
        }
    }
}
