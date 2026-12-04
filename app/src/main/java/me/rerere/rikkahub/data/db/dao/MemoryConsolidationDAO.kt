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
        assistantIds: List<String>,
        since: Long,
        beforeTime: Long,
        beforeId: String,
        limit: Int,
    ): List<ConsolidationSource>

    @Query(
        "SELECT DISTINCT c.assistant_id AS assistantId, c.config FROM conversationentity c " +
            "LEFT JOIN memory_consolidation m ON m.conversation_id = c.id " +
            "WHERE c.assistant_id IN (:assistantIds) AND c.update_at >= :since " +
            "AND c.update_at > COALESCE(m.consolidated_at, 0)"
    )
    suspend fun getUpdatedOwners(assistantIds: List<String>, since: Long): List<ConsolidationSourceOwner>

    @Query(
        "SELECT id, assistant_id AS assistantId, config, update_at AS updatedAt FROM conversationentity WHERE id = :id"
    )
    suspend fun getSource(id: String): ConsolidationSource?

    @Query("SELECT EXISTS(SELECT 1 FROM workspaces WHERE id = :id)")
    suspend fun workspaceExists(id: String): Boolean

    /** [assistantIds] 里有哪些助手存在上次整理之后又有更新的对话 */
    @Query(
        "SELECT DISTINCT c.assistant_id FROM conversationentity AS c " +
            "LEFT JOIN memory_consolidation AS m ON m.conversation_id = c.id " +
            "WHERE c.assistant_id IN (:assistantIds) " +
            "AND c.update_at >= :since " +
            "AND c.update_at > COALESCE(m.consolidated_at, 0)"
    )
    suspend fun getAssistantIdsWithUpdatedConversations(assistantIds: List<String>, since: Long): List<String>

    /** 助手库：这些助手名下、上次整理之后又有更新的会话，按更新时间倒序。 */
    @Query(
        "SELECT c.id FROM conversationentity AS c " +
            "LEFT JOIN memory_consolidation AS m ON m.conversation_id = c.id " +
            "WHERE c.assistant_id IN (:assistantIds) " +
            "AND c.update_at >= :since " +
            "AND c.update_at > COALESCE(m.consolidated_at, 0) " +
            "ORDER BY c.update_at DESC LIMIT :limit"
    )
    suspend fun getUpdatedConversationIds(assistantIds: List<String>, since: Long, limit: Int): List<String>

    /** 项目库里上次整理之后有更新的会话，按持久化的项目 id 过滤。 */
    @Query(
        "SELECT c.id FROM conversationentity AS c " +
            "LEFT JOIN memory_consolidation AS m ON m.conversation_id = c.id " +
            "WHERE c.workspace_id = :workspaceId " +
            "AND c.update_at >= :since " +
            "AND c.update_at > COALESCE(m.consolidated_at, 0) " +
            "ORDER BY c.update_at DESC LIMIT :limit"
    )
    suspend fun getUpdatedConversationIdsInWorkspace(workspaceId: String, since: Long, limit: Int): List<String>

    /** 会话库：只取这一个会话，不跨会话。 */
    @Query(
        "SELECT c.id FROM conversationentity AS c " +
            "LEFT JOIN memory_consolidation AS m ON m.conversation_id = c.id " +
            "WHERE c.id = :conversationId " +
            "AND c.update_at >= :since " +
            "AND c.update_at > COALESCE(m.consolidated_at, 0)"
    )
    suspend fun getUpdatedConversationId(conversationId: String, since: Long): List<String>

    /** 所有存在更新的项目 id，用于恢复进程后给项目库补整理。 */
    @Query(
        "SELECT DISTINCT c.workspace_id FROM conversationentity AS c " +
            "LEFT JOIN memory_consolidation AS m ON m.conversation_id = c.id " +
            "WHERE c.workspace_id <> '' " +
            "AND c.update_at >= :since " +
            "AND c.update_at > COALESCE(m.consolidated_at, 0)"
    )
    suspend fun getWorkspaceIdsWithUpdates(since: Long): List<String>
}

data class ConsolidationSource(val id: String, val assistantId: String, val config: String, val updatedAt: Long)
data class ConsolidationSourceOwner(val assistantId: String, val config: String)
