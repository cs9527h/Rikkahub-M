package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 用量流水补上推理（思考）Token。
 *
 * 与 completion_tokens 的关系是子集：新数据由 Provider 解析后写入，旧流水没有拆分信息，
 * 只能记 0，不按比例反推，避免统计里出现凭空的推理用量。
 */
val Migration_42_43 = object : Migration(42, 43) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `usage_record` ADD COLUMN `reasoning_tokens` INTEGER NOT NULL DEFAULT 0")
    }
}
