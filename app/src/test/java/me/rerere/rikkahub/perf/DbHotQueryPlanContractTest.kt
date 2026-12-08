package me.rerere.rikkahub.perf

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 聊天热路径 DB 查询的索引契约（JVM 层源码校验，CI 单元门禁可跑）。
 *
 * 仪器测试 [me.rerere.rikkahub.data.db.dao.LongChatDbPerfBenchmark] 在真实 Room 上用
 * `EXPLAIN QUERY PLAN` 复核这些查询确实走索引；本测试在源码层先锁住「热查询必须带
 * conversation_id 过滤、排序列对齐复合索引」这一前提，防止后续改查询时悄悄退成全表扫描。
 *
 * 允许的全表扫描是显式、离线维护类操作（附件 JSON 引用扫描、文件引用核对），
 * 不在每条消息的打开/滚动热路径上，单独列在 [ACCEPTED_FULL_SCAN_METHODS]。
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
        val source = source("MessageNodeDAO.kt")

        for (method in nodeHotQueries) {
            val sql = queryForMethod(source, method)
            assertTrue(
                "$method 缺少 conversation_id 过滤，长会话下会退化为全表扫描：$sql",
                sql.contains("conversation_id", ignoreCase = true),
            )
            assertTrue(
                "$method 未按 node_index 排序，无法命中复合索引前缀：$sql",
                sql.contains("node_index", ignoreCase = true),
            )
        }

        // 最新一页 / 上翻游标必须按 node_index 倒序/区间扫描，游标再用 id 做唯一平局打破。
        val latest = queryForMethod(source, "getLatestNodesOfConversation")
        assertTrue("最新一页缺少倒序游标：$latest", latest.contains("ORDER BY", ignoreCase = true))
        val older = queryForMethod(source, "getNodesBefore")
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
        val source = source("ConversationDAO.kt")
        val scopedQueries = listOf(
            "getRecentConversationsOfAssistant",
            "getConversationsOfAssistant",
            "getConversationsOfAssistantPaging",
            "getUnfiledConversationsOfAssistantPaging",
            "getConversationsOfFolderPaging",
            "searchConversationsOfAssistantPaging",
        )
        for (method in scopedQueries) {
            val sql = queryForMethod(source, method)
            assertTrue(
                "$method 缺少助手/文件夹作用域过滤：$sql",
                sql.contains("assistant_id", ignoreCase = true) ||
                    sql.contains("folder_id", ignoreCase = true),
            )
        }
    }

    @Test
    fun `every message_node query except registered maintenance scans scopes by conversation`() {
        val source = source("MessageNodeDAO.kt")
        val methodRegex = Regex(
            """@Query\(([\s\S]*?)\)\s*(?:suspend\s+)?fun\s+(\w+)\s*\("""
        )
        for (match in methodRegex.findAll(source)) {
            val sql = match.groupValues[1]
            val method = match.groupValues[2]
            if (method in acceptedFullScanMethods) continue
            assertTrue(
                "消息节点查询 $method 既未登记为维护扫描，又缺少 conversation_id 作用域：$sql",
                sql.contains("conversation_id", ignoreCase = true),
            )
        }
    }

    private fun source(fileName: String): String {
        val candidates = listOf(File(daoDir, fileName), File(entityDir, fileName))
        val file = candidates.firstOrNull { it.isFile } ?: error("找不到源码文件 $fileName")
        return file.readText()
    }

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
}
