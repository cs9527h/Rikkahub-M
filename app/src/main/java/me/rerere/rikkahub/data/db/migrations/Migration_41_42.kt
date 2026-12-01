package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 用量流水补上提示词缓存写入量（Anthropic cache_creation_input_tokens）。
 *
 * 只加一列，旧记录默认 0；历史数据无法反推缓存写入，保持为 0 而不是伪造。
 */
val Migration_41_42 = object : Migration(41, 42) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `usage_record` ADD COLUMN `cache_write_tokens` INTEGER NOT NULL DEFAULT 0")
    }
}
