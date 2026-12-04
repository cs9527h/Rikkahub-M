package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 44 → 45：会话表补上持久化的项目 id。
 *
 * 项目记忆的分工、整理、删除和迁移都需要按项目筛选会话；`config` 里的 `workspaceId`
 * 是 `ConversationConfig` 的 JSON 字段，直接当查询条件既慢又依赖 JSON1。这里把会话已经
 * 固定的项目 id 冗余成一列：
 * - 老会话从 `config.workspaceId` 回填；
 * - 没有配置（还在跟随助手）的会话留空，仍按助手当前绑定解析；
 * - 只读 `config` 里合法 JSON 的记录，坏数据不阻断升级。
 */
val Migration_44_45 = object : Migration(44, 45) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `conversationentity` ADD COLUMN `workspace_id` TEXT NOT NULL DEFAULT ''")
        db.execSQL(
            "UPDATE `conversationentity` SET `workspace_id` = json_extract(`config`, '$.workspaceId') " +
                "WHERE `config` <> '' " +
                "AND json_valid(`config`) " +
                "AND json_extract(`config`, '$.workspaceId') IS NOT NULL"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_ConversationEntity_workspace_id` " +
                "ON `conversationentity` (`workspace_id`)"
        )
    }
}
