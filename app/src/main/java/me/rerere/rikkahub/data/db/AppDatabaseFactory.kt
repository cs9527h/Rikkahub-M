package me.rerere.rikkahub.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.fts.createMessageFtsTables
import me.rerere.rikkahub.data.db.migrations.Migration_11_12
import me.rerere.rikkahub.data.db.migrations.Migration_13_14
import me.rerere.rikkahub.data.db.migrations.Migration_14_15
import me.rerere.rikkahub.data.db.migrations.Migration_15_16
import me.rerere.rikkahub.data.db.migrations.Migration_27_28
import me.rerere.rikkahub.data.db.migrations.Migration_30_31
import me.rerere.rikkahub.data.db.migrations.Migration_32_33
import me.rerere.rikkahub.data.db.migrations.Migration_34_35
import me.rerere.rikkahub.data.db.migrations.Migration_35_36
import me.rerere.rikkahub.data.db.migrations.Migration_36_37
import me.rerere.rikkahub.data.db.migrations.Migration_37_38
import me.rerere.rikkahub.data.db.migrations.Migration_38_39
import me.rerere.rikkahub.data.db.migrations.Migration_39_40
import me.rerere.rikkahub.data.db.migrations.Migration_40_41
import me.rerere.rikkahub.data.db.migrations.Migration_41_42
import me.rerere.rikkahub.data.db.migrations.Migration_42_43
import me.rerere.rikkahub.data.db.migrations.Migration_44_45
import me.rerere.rikkahub.data.db.migrations.Migration_45_46
import me.rerere.rikkahub.data.db.migrations.Migration_6_7
import me.rerere.rikkahub.utils.DiagnosticsMetrics
import java.io.File

/**
 * 迁移计时包装：只记录这一条迁移的真实耗时，异常原样抛出。
 *
 * #638 的 DB_MIGRATION_MS 只有包在真实 Migration 上才是真数据；直接给
 * `create()` 计时会把「打开数据库 + 建 FTS 表」也算成迁移。
 */
internal object MetricTimerMigration {
    fun timed(migration: Migration): Migration = object : Migration(migration.startVersion, migration.endVersion) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val startedAt = System.nanoTime()
            try {
                migration.migrate(db)
            } catch (t: Throwable) {
                DiagnosticsMetrics.recordError(DiagnosticsMetrics.ErrorCode.DB_MIGRATION_FAILED)
                throw t
            } finally {
                DiagnosticsMetrics.record(
                    DiagnosticsMetrics.MetricId.DB_MIGRATION_MS,
                    (System.nanoTime() - startedAt) / 1_000_000,
                )
            }
        }
    }
}

/** Shared schema, migrations and extensions for the app and staged backup validation. */
internal object AppDatabaseFactory {
    fun create(context: Context, name: String = SQLiteConfiguration.DATABASE_NAME): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, name)
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .addMigrations(
                MetricTimerMigration.timed(Migration_6_7),
                MetricTimerMigration.timed(Migration_11_12),
                MetricTimerMigration.timed(Migration_13_14),
                MetricTimerMigration.timed(Migration_14_15),
                MetricTimerMigration.timed(Migration_15_16),
                MetricTimerMigration.timed(Migration_27_28),
                MetricTimerMigration.timed(Migration_30_31),
                MetricTimerMigration.timed(Migration_32_33),
                MetricTimerMigration.timed(Migration_34_35),
                MetricTimerMigration.timed(Migration_35_36),
                MetricTimerMigration.timed(Migration_36_37),
                MetricTimerMigration.timed(Migration_37_38),
                MetricTimerMigration.timed(Migration_38_39),
                MetricTimerMigration.timed(Migration_39_40),
                MetricTimerMigration.timed(Migration_40_41),
                MetricTimerMigration.timed(Migration_41_42),
                MetricTimerMigration.timed(Migration_42_43),
                MetricTimerMigration.timed(Migration_44_45),
                MetricTimerMigration.timed(Migration_45_46),
            )
            .addCallback(object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    // 旧版本搜索用 jieba 分词，会把词典解压到这里（约 14MB），现在不再需要
                    File(context.filesDir, "simple_dict").takeIf { it.exists() }?.deleteRecursively()
                    createMessageFtsTables(db)
                }
            })
            .openHelperFactory(SQLiteConfiguration.openHelperFactory(context))
            .build()
}
