package me.rerere.rikkahub.data.ai.memory

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.migrations.Migration_41_42
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 41 → 42 只给用量流水补一列缓存写入量，已有流水一行都不能丢、也不能被改。
 */
@RunWith(AndroidJUnit4::class)
class UsageRecordMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        RequerySQLiteOpenHelperFactory(),
    )

    @Test
    fun addsCacheWriteColumnAndKeepsExistingUsageRows() {
        val name = "usage-record-v41"
        helper.createDatabase(name, 41).use { db ->
            db.execSQL(
                "INSERT INTO usage_record (created_at, source, provider_id, model_id, model_name, " +
                    "assistant_id, conversation_id, prompt_tokens, completion_tokens, cached_tokens) " +
                    "VALUES (1000, 'CHAT', 'provider', 'model', 'display', 'assistant', 'conversation', 1200, 300, 800)",
            )
            db.execSQL(
                "INSERT INTO usage_record (created_at, source, prompt_tokens, completion_tokens, cached_tokens) " +
                    "VALUES (2000, 'TITLE', 50, 10, 0)",
            )
        }
        helper.runMigrationsAndValidate(name, 42, true, Migration_41_42).use { db ->
            db.query(
                "SELECT prompt_tokens, completion_tokens, cached_tokens, cache_write_tokens " +
                    "FROM usage_record ORDER BY created_at",
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1200, cursor.getInt(0))
                assertEquals(300, cursor.getInt(1))
                assertEquals(800, cursor.getInt(2))
                assertEquals("旧流水没有缓存写入数据，只能记 0，不能反推", 0, cursor.getInt(3))
                assertTrue(cursor.moveToNext())
                assertEquals(50, cursor.getInt(0))
                assertEquals(0, cursor.getInt(3))
            }
        }
    }
}
