package me.rerere.rikkahub.perf

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 聊天热路径 DB 查询的索引契约（JVM 层源码校验，CI 单元门禁可跑）。
 *
 * 仪器测试 [me.rerere.rikkahub.data.db.dao.LongChatDbPerfBenchmark] 在真实 Room 上用
 * `EXPLAIN QUERY PLAN` 复核这些查询确实走索引；本测试在源码层先锁住「热 SELECT 必须带
 * conversation_id 过滤、排序列对齐复合索引」这一前提，防止后续改查询时悄悄退化成全表扫描。
 *
 * 允许的跨表扫描/聚合是显式维护路径（附件 JSON 引用扫描、全量计数），不在每条消息的
 * 打开/滚动热路径上，单独列在 [ACCEPTED_FULL_SCAN_METHODS]。
 */
class DbHotQueryPlanContractTest {

    private val daoDir = File("src/main/java/me/rerere/rikkahub/data/db/dao")
    private val entityDir = File("src/main/java/me/rerere/rikkahub/data/db/entity")

    /** 必须带 conversation_id 过滤、走复合索引的消息节点热查询。 */
    private val nodeHotQueries = listOf(
        "getLatestNodesOfConversation",
        "getNodesBefore",
        "countNodesOfConversation",
        "estimateHistory",
    )

    /** 允许不带 conversation_id 的跨表扫描/聚合（维护/清理/全量统计路径，非每帧热路径）。 */
    private val acceptedFullScanMethods = setOf(
        "hasFileReference",
        "countAll",
    )

    @Test
    fun `hot node queries filter by conversation_id and align with composite index`() {
        val blocks = queryBlocks(source("MessageNodeDAO.kt"))
        val byName = blocks.toMap()

        for (method in nodeHotQueries) {
            val sql = byName[method] ?: error("未找到 $method 的 @Query")
            assertTrue(
                "$method 缺少 conversation_id 过滤，长会话下会退化为全表扫描：$sql",
                sql.contains("conversation_id", ignoreCase = true),
            )
        }

        // 列表/键集翻页查询必须按 node_index 走复合索引前缀；计数/估算查询不排序，不要求该列。
        for (method in listOf("getLatestNodesOfConversation", "getNodesBefore")) {
            val sql = byName[method] ?: error("未找到 $method 的 @Query")
            assertTrue(
                "$method 未按 node_index 排序，无法命中复合索引前缀：$sql",
                sql.contains("node_index", ignoreCase = true),
            )
        }

        val latest = byName.getValue("getLatestNodesOfConversation")
        assertTrue("最新一页缺少倒序游标：$latest", latest.contains("ORDER BY", ignoreCase = true))
        val older = byName.getValue("getNodesBefore")
        assertTrue("上翻游标缺少区间条件：$older", older.contains("node_index", ignoreCase = true))
    }

    @Test
    fun `message_node entity declares composite conversation node index`() {
        val entity = source("MessageNodeEntity.kt")
        assertTrue(
            "message_node 缺少 (conversation_id, node_index) 复合索引声明",
            entity.contains("conversation_id", ignoreCase = true) &&
                entity.contains("node_index", ignoreCase = true) &&
                entity.contains("Index(", ignoreCase = true),
        )
    }

    @Test
    fun `conversation list queries filter by assistant or folder scope`() {
        val blocks = queryBlocks(source("ConversationDAO.kt"))
        val byName = blocks.toMap()
        val scopedQueries = listOf(
            "getRecentConversationsOfAssistant",
            "getConversationsOfAssistant",
            "getConversationsOfAssistantPaging",
            "getUnfiledConversationsOfAssistantPaging",
            "getConversationsOfFolderPaging",
            "searchConversationsOfAssistantPaging",
        )
        for (method in scopedQueries) {
            val sql = byName[method] ?: error("未找到 $method 的 @Query")
            assertTrue(
                "$method 缺少助手/文件夹作用域过滤：$sql",
                sql.contains("assistant_id", ignoreCase = true) ||
                    sql.contains("folder_id", ignoreCase = true),
            )
        }
    }

    @Test
    fun `every message_node SELECT except registered maintenance scans scopes by conversation`() {
        val blocks = queryBlocks(source("MessageNodeDAO.kt"))
        for ((method, sql) in blocks) {
            if (method in acceptedFullScanMethods) continue
            // DELETE/UPDATE 按主键删除不属于读路径全表扫描，不强制 conversation 作用域。
            if (!sql.trimStart().startsWith("SELECT", ignoreCase = true)) continue
            assertTrue(
                "消息节点 SELECT $method 既未登记为维护扫描，又缺少 conversation_id 作用域：$sql",
                sql.contains("conversation_id", ignoreCase = true),
            )
        }
    }

    private fun source(fileName: String): String {
        val candidates = listOf(File(daoDir, fileName), File(entityDir, fileName))
        val file = candidates.firstOrNull { it.isFile } ?: error("找不到源码文件 $fileName")
        return file.readText()
    }

    /** 解析 DAO 里每个 `@Query(...) fun name(` 块，返回方法名到 SQL 文本（去掉引号与括号）。 */
    private fun queryBlocks(source: String): List<Pair<String, String>> {
        val methodRegex = Regex("fun\\s+(\\w+)\\s*\\(")
        val blocks = mutableListOf<Pair<String, String>>()
        for (match in methodRegex.findAll(source)) {
            val name = match.groupValues[1]
            val queryIdx = source.lastIndexOf("@Query(", match.range.first)
            if (queryIdx < 0) continue
            val openParen = source.indexOf("(", queryIdx)
            if (openParen < 0) continue
            val sql = source.substring(openParen + 1, match.range.first)
                .trim()
                .removeSuffix(")")
                .trim()
                .replace("\"\"\"", " ")
                .replace("\"", " ")
                .replace("+", " ")
            blocks += name to sql
        }
        return blocks
    }
}
