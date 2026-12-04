package me.rerere.rikkahub.data.db.dao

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

    /** 只读小的归属元数据；先匹配目标库，再加载会话正文。 */
    @Query(
        "SELECT c.id, c.assistant_id AS assistantId, c.config, c.update_at AS updatedAt FROM conversationentity c " +
            "LEFT JOIN memory_consolidation m ON m.conversation_id = c.id " +
            "WHERE c.assistant_id IN (:assistantIds) AND c.update_at >= :since " +
            "AND c.update_at > COALESCE(m.consolidated_at, 0) " +
            "AND (c.update_at < :beforeTime OR (c.update_at = :beforeTime AND c.id < :beforeId)) " +
            "ORDER BY c.update_at DESC, c.id DESC LIMIT :limit"
    )
    suspend fun getUpdatedSources(
        assistantIds: List<String>, since: Long, beforeTime: Long, beforeId: String, limit: Int,
    ): List<ConsolidationSource>

    @Query(
        "SELECT DISTINCT c.assistant_id AS assistantId, c.config FROM conversationentity c " +
            "LEFT JOIN memory_consolidation m ON m.conversation_id = c.id " +
            "WHERE c.assistant_id IN (:assistantIds) AND c.update_at >= :since " +
            "AND c.update_at > COALESCE(m.consolidated_at, 0)"
    )
    suspend fun getUpdatedOwners(assistantIds: List<String>, since: Long): List<ConsolidationSourceOwner>

    @Query("SELECT id, assistant_id AS assistantId, config, update_at AS updatedAt FROM conversationentity WHERE id = :id")
    suspend fun getSource(id: String): ConsolidationSource?

    @Query("SELECT EXISTS(SELECT 1 FROM workspaces WHERE id = :id)")
    suspend fun workspaceExists(id: String): Boolean
}

data class ConsolidationSource(val id: String, val assistantId: String, val config: String, val updatedAt: Long)
data class ConsolidationSourceOwner(val assistantId: String, val config: String)
