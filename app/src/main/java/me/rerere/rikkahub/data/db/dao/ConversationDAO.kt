package me.rerere.rikkahub.data.db.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import me.rerere.rikkahub.data.db.entity.ConversationEntity
import me.rerere.rikkahub.data.repository.LightConversationEntity

@Dao
interface ConversationDAO {
    @Query("SELECT * FROM conversationentity ORDER BY is_pinned DESC, update_at DESC")
    fun getAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversationentity ORDER BY is_pinned DESC, update_at DESC, id DESC")
    fun getAllPaging(): PagingSource<Int, ConversationEntity>

    @Query("SELECT * FROM conversationentity WHERE assistant_id = :assistantId ORDER BY is_pinned DESC, update_at DESC")
    fun getConversationsOfAssistant(assistantId: String): Flow<List<ConversationEntity>>

    @Query("SELECT title FROM conversationentity WHERE assistant_id = :assistantId")
    suspend fun getTitlesOfAssistant(assistantId: String): List<String>

    @Query(
        "SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, create_at as createAt, update_at as updateAt, folder_id as folderId FROM conversationentity WHERE assistant_id = :assistantId ORDER BY is_pinned DESC, update_at DESC, id DESC"
    )
    fun getConversationsOfAssistantPaging(assistantId: String): PagingSource<Int, LightConversationEntity>

    @Query(
        "SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, create_at as createAt, update_at as updateAt, folder_id as folderId FROM conversationentity WHERE assistant_id = :assistantId AND folder_id = '' ORDER BY is_pinned DESC, CASE WHEN :sortByCreateTime THEN create_at ELSE update_at END DESC, id DESC"
    )
    fun getUnfiledConversationsOfAssistantPaging(
        assistantId: String,
        sortByCreateTime: Boolean,
    ): PagingSource<Int, LightConversationEntity>

    @Query(
        "SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, create_at as createAt, update_at as updateAt, folder_id as folderId FROM conversationentity WHERE folder_id = :folderId ORDER BY is_pinned DESC, CASE WHEN :sortByCreateTime THEN create_at ELSE update_at END DESC, id DESC"
    )
    fun getConversationsOfFolderPaging(
        folderId: String,
        sortByCreateTime: Boolean,
    ): PagingSource<Int, LightConversationEntity>

    @Query(
        "SELECT * FROM conversationentity WHERE assistant_id = :assistantId ORDER BY is_pinned DESC, update_at DESC, id DESC LIMIT :limit"
    )
    suspend fun getRecentConversationsOfAssistant(assistantId: String, limit: Int): List<ConversationEntity>

    @Query(
        "SELECT * FROM conversationentity WHERE title LIKE '%' || :searchText || '%' ORDER BY is_pinned DESC, update_at DESC"
    )
    fun searchConversations(searchText: String): Flow<List<ConversationEntity>>

    @Query(
        "SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, create_at as createAt, update_at as updateAt, folder_id as folderId FROM conversationentity WHERE title LIKE '%' || :searchText || '%' ORDER BY is_pinned DESC, update_at DESC, id DESC"
    )
    fun searchConversationsPaging(searchText: String): PagingSource<Int, LightConversationEntity>

    @Query(
        "SELECT * FROM conversationentity WHERE assistant_id = :assistantId AND title LIKE '%' || :searchText || '%' ORDER BY is_pinned DESC, update_at DESC"
    )
    fun searchConversationsOfAssistant(assistantId: String, searchText: String): Flow<List<ConversationEntity>>

    @Query(
        "SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, create_at as createAt, update_at as updateAt, folder_id as folderId FROM conversationentity WHERE assistant_id = :assistantId AND title LIKE '%' || :searchText || '%' ORDER BY is_pinned DESC, update_at DESC, id DESC"
    )
    fun searchConversationsOfAssistantPaging(
        assistantId: String,
        searchText: String
    ): PagingSource<Int, LightConversationEntity>

    @Query("SELECT * FROM conversationentity WHERE id = :id")
    fun getConversationFlowById(id: String): Flow<ConversationEntity?>

    @Query("SELECT id FROM conversationentity")
    suspend fun getAllIds(): List<String>

    @Query("SELECT * FROM conversationentity WHERE id = :id")
    suspend fun getConversationById(id: String): ConversationEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM conversationentity WHERE id = :id)")
    suspend fun existsById(id: String): Boolean

    @Insert
    suspend fun insert(conversation: ConversationEntity)

    @Update
    suspend fun update(conversation: ConversationEntity)

    @Delete
    suspend fun delete(conversation: ConversationEntity)

    @Query("UPDATE conversationentity SET nodes = '[]' WHERE id = :id")
    suspend fun resetConversationNodes(id: String)

    @Query("DELETE FROM conversationentity WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM conversationentity")
    suspend fun deleteAll()

    @Query("SELECT * FROM conversationentity WHERE is_pinned = 1 ORDER BY update_at DESC")
    fun getPinnedConversations(): Flow<List<ConversationEntity>>

    @Query("UPDATE conversationentity SET is_pinned = :isPinned WHERE id = :id")
    suspend fun updatePinStatus(id: String, isPinned: Boolean)

    @Query("UPDATE conversationentity SET assistant_id = :assistantId, folder_id = '' WHERE id = :id")
    suspend fun updateAssistantId(id: String, assistantId: String)

    @Query("UPDATE conversationentity SET folder_id = :folderId WHERE id = :id")
    suspend fun updateFolderId(id: String, folderId: String)

    @Query("UPDATE conversationentity SET title = :title WHERE id = :id")
    suspend fun updateTitle(id: String, title: String)

    @Query("UPDATE conversationentity SET custom_system_prompt = :customSystemPrompt WHERE id = :id")
    suspend fun updateCustomSystemPrompt(id: String, customSystemPrompt: String)

    @Query("UPDATE conversationentity SET suggestions = :chatSuggestions WHERE id = :id")
    suspend fun updateChatSuggestions(id: String, chatSuggestions: String)

    @Query(
        "UPDATE conversationentity SET config = :config, mode_injection_ids = :modeInjectionIds, " +
            "lorebook_ids = :lorebookIds, workspace_cwd = :workspaceCwd, workspace_id = :workspaceId WHERE id = :id"
    )
    suspend fun updateConfig(
        id: String,
        config: String,
        modeInjectionIds: String,
        lorebookIds: String,
        workspaceCwd: String,
        workspaceId: String = "",
    )

    @Query("UPDATE conversationentity SET folder_id = '' WHERE folder_id = :folderId")
    suspend fun clearFolder(folderId: String)

    /**
     * 记忆整理的历史来源。[owner] 是助手 id：每个助手的记忆库只该吸收自己的聊天，
     * 传 null 表示全局记忆库，允许整理所有助手的聊天。
     */
    @Query("""
        SELECT id, title, create_at AS createdAt, update_at AS updatedAt
        FROM conversationentity
        WHERE create_at >= :from AND create_at < :until
          AND (:owner IS NULL OR assistant_id = :owner)
        ORDER BY create_at DESC, id
    """)
    suspend fun historySources(from: Long, until: Long, owner: String? = null): List<HistoryConversationSource>

    /** 增量整理：只取上次整理之后有改动的会话（新建或继续聊过）。[owner] 含义同 [historySources]。 */
    @Query("""
        SELECT id, title, create_at AS createdAt, update_at AS updatedAt
        FROM conversationentity
        WHERE update_at > :since
          AND (:owner IS NULL OR assistant_id = :owner)
        ORDER BY update_at DESC, id
    """)
    suspend fun historySourcesUpdatedSince(
        since: Long,
        owner: String? = null,
    ): List<HistoryConversationSource>

    /** 项目归属由已固定的会话配置决定；这里仅读取来源元数据，不读取消息或旧 nodes JSON。 */
    @Query("""
        SELECT id, title, create_at AS createdAt, update_at AS updatedAt, assistant_id AS assistantId, config
        FROM conversationentity
        WHERE assistant_id IN (:assistantIds)
          AND ((:since IS NULL AND create_at >= :from AND create_at < :until)
              OR (:since IS NOT NULL AND update_at > :since))
        ORDER BY CASE WHEN :since IS NULL THEN create_at ELSE update_at END DESC, id
    """)
    suspend fun historyProjectSources(
        assistantIds: List<String>,
        from: Long,
        until: Long,
        since: Long?,
    ): List<ProjectHistoryConversationSource>

    @Query("""
        SELECT id, title, create_at AS createdAt, update_at AS updatedAt, assistant_id AS assistantId, config
        FROM conversationentity WHERE id = :id
    """)
    suspend fun historyProjectSource(id: String): ProjectHistoryConversationSource?

    @Query("""
        SELECT id, title, create_at AS createdAt, update_at AS updatedAt, assistant_id AS assistantId, config
        FROM conversationentity WHERE id IN (:ids)
    """)
    suspend fun historyProjectSourcesById(ids: List<String>): List<ProjectHistoryConversationSource>

    /**
     * 按记忆作用域取历史来源：助手、项目、会话三种过滤互斥，全为 null 表示全局。
     *
     * 项目过滤读 `workspace_id`（会话固定项目时持久化的列），不读助手 id；
     * 会话过滤只给会话自己的库用，绝不跨会话。
     */
    @Query("""
        SELECT id, title, create_at AS createdAt, update_at AS updatedAt
        FROM conversationentity
        WHERE create_at >= :from AND create_at < :until
          AND (:assistantId IS NULL OR assistant_id = :assistantId)
          AND (:workspaceId IS NULL OR workspace_id = :workspaceId)
          AND (:conversationId IS NULL OR id = :conversationId)
        ORDER BY create_at DESC, id
    """)
    suspend fun historySourcesScoped(
        from: Long,
        until: Long,
        assistantId: String? = null,
        workspaceId: String? = null,
        conversationId: String? = null,
    ): List<HistoryConversationSource>

    /** [historySourcesScoped] 的增量版本：只取上次整理之后有改动的会话。 */
    @Query("""
        SELECT id, title, create_at AS createdAt, update_at AS updatedAt
        FROM conversationentity
        WHERE update_at > :since
          AND (:assistantId IS NULL OR assistant_id = :assistantId)
          AND (:workspaceId IS NULL OR workspace_id = :workspaceId)
          AND (:conversationId IS NULL OR id = :conversationId)
        ORDER BY update_at DESC, id
    """)
    suspend fun historySourcesUpdatedSinceScoped(
        since: Long,
        assistantId: String? = null,
        workspaceId: String? = null,
        conversationId: String? = null,
    ): List<HistoryConversationSource>

    @Query("SELECT update_at FROM conversationentity WHERE id = :id")
    suspend fun historyRevision(id: String): Long?

    @Query("SELECT COUNT(*) FROM conversationentity")
    suspend fun countAll(): Int

    @Query("SELECT assistant_id AS assistantId, COUNT(*) AS count FROM conversationentity GROUP BY assistant_id")
    suspend fun countByAssistant(): List<AssistantConversationCount>

    @Query(
        "SELECT strftime('%Y-%m-%d', create_at/1000, 'unixepoch', 'localtime') AS day, " +
            "COUNT(*) AS count " +
            "FROM conversationentity " +
            "WHERE create_at >= :startMillis " +
            "GROUP BY day"
    )
    suspend fun getConversationCountPerDay(startMillis: Long): List<ConversationDayCount>
}

data class ConversationDayCount(val day: String, val count: Int)

data class AssistantConversationCount(val assistantId: String, val count: Int)

data class HistoryConversationSource(val id: String, val title: String, val createdAt: Long, val updatedAt: Long)

data class ProjectHistoryConversationSource(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val assistantId: String,
    val config: String,
) {
    fun toHistorySource() = HistoryConversationSource(id, title, createdAt, updatedAt)
}
