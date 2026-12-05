package me.rerere.rikkahub.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import me.rerere.rikkahub.data.db.entity.MessageNodeEntity

@Dao
interface MessageNodeDAO {
    // 使用与 messages 相同的 JSON 编码，保守保留所有分支中出现的 URL。
    @Query("SELECT EXISTS(SELECT 1 FROM message_node WHERE instr(messages, :encodedFileUrl) > 0)")
    suspend fun hasFileReference(encodedFileUrl: String): Boolean

    @Query("SELECT * FROM message_node WHERE conversation_id = :conversationId ORDER BY node_index ASC")
    suspend fun getNodesOfConversation(conversationId: String): List<MessageNodeEntity>

    @Query("SELECT COUNT(*) FROM message_node WHERE conversation_id = :conversationId")
    suspend fun countNodesOfConversation(conversationId: String): Int

    /** 最近一页；按 node_index 倒序走 (conversation_id,node_index) 索引，避免先全量排序再 offset。 */
    @Query(
        "SELECT * FROM message_node WHERE conversation_id = :conversationId " +
            "ORDER BY node_index DESC, id DESC LIMIT :limit"
    )
    suspend fun getLatestNodesOfConversation(conversationId: String, limit: Int): List<MessageNodeEntity>

    /** 键集分页：严格取 node_index 之前的节点，同一 node_index 用 id 打破平局，避免并发插入导致重复/跳页。 */
    @Query(
        "SELECT * FROM message_node WHERE conversation_id = :conversationId " +
            "AND (node_index < :beforeIndex OR (node_index = :beforeIndex AND id < :beforeId)) " +
            "ORDER BY node_index DESC, id DESC LIMIT :limit"
    )
    suspend fun getNodesBefore(
        conversationId: String,
        beforeIndex: Int,
        beforeId: String,
        limit: Int,
    ): List<MessageNodeEntity>

    /** 手动 OFFSET 翻页：同一 node_index 的行必须用 id 定序，否则翻页会重复或漏行。 */
    @Query(
        "SELECT * FROM message_node WHERE conversation_id = :conversationId " +
            "ORDER BY node_index ASC, id ASC LIMIT :limit OFFSET :offset"
    )
    suspend fun getNodesOfConversationPaged(
        conversationId: String,
        limit: Int,
        offset: Int
    ): List<MessageNodeEntity>

    @Query("""
        SELECT * FROM message_node WHERE conversation_id = :conversationId
          AND (node_index > :index OR (node_index = :index AND id > :id))
        ORDER BY node_index, id LIMIT :limit
    """)
    suspend fun nextHistoryNodes(conversationId: String, index: Int, id: String, limit: Int): List<MessageNodeEntity>

    @Query("SELECT * FROM message_node WHERE conversation_id = :conversationId AND id = :id")
    suspend fun historyNode(conversationId: String, id: String): MessageNodeEntity?

    @Query("SELECT COUNT(*) AS nodes, COALESCE(SUM(length(messages)), 0) AS characters FROM message_node WHERE conversation_id IN (:ids)")
    suspend fun estimateHistory(ids: List<String>): HistorySize

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(nodes: List<MessageNodeEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(node: MessageNodeEntity)

    @Update
    suspend fun update(node: MessageNodeEntity)

    @Query("DELETE FROM message_node WHERE conversation_id = :conversationId")
    suspend fun deleteByConversation(conversationId: String)

    @Query("DELETE FROM message_node WHERE id = :nodeId")
    suspend fun deleteById(nodeId: String)

    // 消息节点数（重新生成的分支不另算）
    @Query("SELECT COUNT(*) FROM message_node")
    suspend fun countAll(): Int
}

data class HistorySize(val nodes: Long, val characters: Long)
