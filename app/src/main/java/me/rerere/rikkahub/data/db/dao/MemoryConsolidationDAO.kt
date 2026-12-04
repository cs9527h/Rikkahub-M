package me.rerere.rikkahub.data.db.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import me.rerere.rikkahub.data.db.entity.MemoryConsolidationEntity

@Dao
interface MemoryConsolidationDAO {
    @Query("SELECT consolidated_at FROM memory_consolidation WHERE conversation_id = :conversationId")
    suspend fun getConsolidatedAt(conversationId: String): Long?

    @Upsert
    suspend fun upsert(entity: MemoryConsolidationEntity)

    /** 先按会话作用域筛选，再为合格候选加载聊天正文；不读取旧的内联 nodes 列。 */
    @Query(
        "SELECT c.id, c.assistant_id, c.config, c.update_at FROM conversationentity AS c " +
            "LEFT JOIN memory_consolidation AS m ON m.conversation_id = c.id " +
            "WHERE c.assistant_id IN (:assistantIds) " +
            "AND c.update_at >= :since " +
            "AND c.update_at > COALESCE(m.consolidated_at, 0) " +
            "AND (c.update_at < :beforeUpdateAt OR (c.update_at = :beforeUpdateAt AND c.id < :beforeId)) " +
            "ORDER BY c.update_at DESC, c.id DESC LIMIT :limit"
    )
    suspend fun getUpdatedSources(
        assistantIds: List<String>,
        since: Long,
        limit: Int,
        beforeUpdateAt: Long = Long.MAX_VALUE,
        beforeId: String = "",
    ): List<ConsolidationSource>

    @Query("SELECT id, assistant_id, config, update_at FROM conversationentity WHERE id = :id")
    suspend fun getSource(id: String): ConsolidationSource?

    /** 扫描目标作用域，不为工作区相同的多份对话加载聊天正文。 */
    @Query(
        "SELECT DISTINCT c.assistant_id, c.config FROM conversationentity AS c " +
            "LEFT JOIN memory_consolidation AS m ON m.conversation_id = c.id " +
            "WHERE c.assistant_id IN (:assistantIds) " +
            "AND c.update_at >= :since " +
            "AND c.update_at > COALESCE(m.consolidated_at, 0)"
    )
    suspend fun getUpdatedScopes(assistantIds: List<String>, since: Long): List<ConsolidationSourceScope>
}

data class ConsolidationSource(
    val id: String,
    @ColumnInfo("assistant_id") val assistantId: String,
    val config: String,
    @ColumnInfo("update_at") val updateAt: Long,
)

data class ConsolidationSourceScope(
    @ColumnInfo("assistant_id") val assistantId: String,
    val config: String,
)
