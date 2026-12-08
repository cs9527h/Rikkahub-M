package me.rerere.rikkahub.data.db.dao

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import me.rerere.rikkahub.data.db.entity.ConversationEntity
import me.rerere.rikkahub.data.db.entity.MessageNodeEntity
import me.rerere.rikkahub.perf.PerfBenchmarkSupport
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.uuid.Uuid

/**
 * 2.4.0 性能专项：长会话（1 万 / 2 万节点）DB 热路径基准。
 *
 * 跑在真实 Room（仪器测试，CI connected job）上，覆盖聊天打开 / 上翻 / 计数 /
 * 历史估算 / 收藏定位这几条每会话必走的查询。每条查询：
 * 1. 先做正确性断言（页数、节点数与真实入库量一致）；
 * 2. `EXPLAIN QUERY PLAN` 复核走 `(conversation_id, node_index)` 复合索引，
 *    不允许对 message_node 退化成全表 SCAN；
 * 3. 采集 20 次 nanoTime 样本，按中位 / p95 记录到 `LONG_CHAT_DB_PERF` 日志。
 *
 * 计时数字只作趋势与回归参考（共享模拟器波动大），不拿紧阈值当验收；真机数字进
 * 2.4.0 性能报告的「待真机验收」一节。
 */
@RunWith(AndroidJUnit4::class)
class LongChatDbPerfBenchmark {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun `hot queries stay indexed and bounded at ten and twenty thousand nodes`() = runBlocking {
        for (total in listOf(10_000, 20_000)) {
            val dbName = "rm-perf-db-$total-${System.nanoTime()}"
            val db = AppDatabaseFactory.create(context, dbName)
            try {
                val conversationId = Uuid.random().toString()
                seedConversation(db, conversationId, total)

                val nodeDao = db.messageNodeDao()
                val latest = nodeDao.getLatestNodesOfConversation(conversationId, PAGE_SIZE)
                assertEquals("最新一页条数不符", PAGE_SIZE, latest.size)
                val older = nodeDao.getNodesBefore(
                    conversationId,
                    latest.first().nodeIndex,
                    latest.first().id,
                    PAGE_SIZE,
                )
                assertEquals("上翻一页条数不符", PAGE_SIZE, older.size)
                assertEquals("入库节点数不符", total, nodeDao.countNodesOfConversation(conversationId))
                val history = nodeDao.estimateHistory(listOf(conversationId))
                assertEquals("历史估算节点数不符", total.toLong(), history.nodes)

                assertIndexed(db, conversationId)

                val latestSamples = List(ITERATIONS) {
                    PerfBenchmarkSupport.measure {
                        nodeDao.getLatestNodesOfConversation(conversationId, PAGE_SIZE)
                    }
                }
                val olderSamples = List(ITERATIONS) {
                    PerfBenchmarkSupport.measure {
                        nodeDao.getNodesBefore(
                            conversationId,
                            latest.first().nodeIndex,
                            latest.first().id,
                            PAGE_SIZE,
                        )
                    }
                }
                val countSamples = List(ITERATIONS) {
                    PerfBenchmarkSupport.measure { nodeDao.countNodesOfConversation(conversationId) }
                }
                val estimateSamples = List(ITERATIONS) {
                    PerfBenchmarkSupport.measure { nodeDao.estimateHistory(listOf(conversationId)) }
                }
                val favoriteSamples = List(ITERATIONS) {
                    PerfBenchmarkSupport.measure {
                        db.favoriteDao().getFavoriteNodeIdsOfConversation(conversationId)
                    }
                }

                PerfBenchmarkSupport.record("latest-page", latestSamples, mapOf("nodes" to total.toString()))
                PerfBenchmarkSupport.record("older-page", olderSamples, mapOf("nodes" to total.toString()))
                PerfBenchmarkSupport.record("count-nodes", countSamples, mapOf("nodes" to total.toString()))
                PerfBenchmarkSupport.record("estimate-history", estimateSamples, mapOf("nodes" to total.toString()))
                PerfBenchmarkSupport.record("favorite-lookup", favoriteSamples, mapOf("nodes" to total.toString()))
            } finally {
                db.close()
                File(context.getDatabasePath(dbName).absolutePath).delete()
            }
        }
    }

    private suspend fun seedConversation(db: AppDatabase, conversationId: String, total: Int) {
        val now = System.currentTimeMillis()
        db.conversationDao().insert(
            ConversationEntity(
                id = conversationId,
                assistantId = "0950e2dc-9bd5-4801-afa3-aa887aa36b4e",
                title = "perf-$total",
                nodes = "[]",
                createAt = now,
                updateAt = now,
                chatSuggestions = "[]",
                isPinned = false,
            ),
        )
        (0 until total).chunked(CHUNK_SIZE).forEach { chunk ->
            db.messageNodeDao().insertAll(
                chunk.map { index ->
                    MessageNodeEntity(
                        id = Uuid.random().toString(),
                        conversationId = conversationId,
                        nodeIndex = index,
                        messages = JsonInstant.encodeToString(
                            listOf(
                                UIMessage(
                                    role = if (index % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT,
                                    parts = listOf(UIMessagePart.Text("perf message $index")),
                                ),
                            ),
                        ),
                        selectIndex = 0,
                    )
                },
            )
        }
    }

    private fun assertIndexed(db: AppDatabase, conversationId: String) {
        val sqlite = db.openHelper.readableDatabase

        val latestPlan = PerfBenchmarkSupport.explainPlan(
            sqlite,
            "SELECT * FROM message_node WHERE conversation_id = ? ORDER BY node_index DESC, id DESC LIMIT $PAGE_SIZE",
            arrayOf<Any?>(conversationId),
        )
        assertTrue("最新一页未走索引: $latestPlan", PerfBenchmarkSupport.planSearchesTable(latestPlan, "message_node"))
        assertFalse("最新一页出现全表扫描: $latestPlan", PerfBenchmarkSupport.planHasFullScan(latestPlan, "message_node"))

        val olderPlan = PerfBenchmarkSupport.explainPlan(
            sqlite,
            "SELECT * FROM message_node WHERE conversation_id = ? " +
                "AND (node_index < 0 OR (node_index = 0 AND id < ?)) ORDER BY node_index DESC, id DESC LIMIT $PAGE_SIZE",
            arrayOf<Any?>(conversationId, Uuid.random().toString()),
        )
        assertTrue("上翻一页未走索引: $olderPlan", PerfBenchmarkSupport.planSearchesTable(olderPlan, "message_node"))
        assertFalse("上翻一页出现全表扫描: $olderPlan", PerfBenchmarkSupport.planHasFullScan(olderPlan, "message_node"))

        val countPlan = PerfBenchmarkSupport.explainPlan(
            sqlite,
            "SELECT COUNT(*) FROM message_node WHERE conversation_id = ?",
            arrayOf<Any?>(conversationId),
        )
        assertTrue("计数查询未走索引: $countPlan", PerfBenchmarkSupport.planSearchesTable(countPlan, "message_node"))
        assertFalse("计数查询出现全表扫描: $countPlan", PerfBenchmarkSupport.planHasFullScan(countPlan, "message_node"))
    }

    private companion object {
        const val PAGE_SIZE = 120
        const val ITERATIONS = 20
        const val CHUNK_SIZE = 500
    }
}
