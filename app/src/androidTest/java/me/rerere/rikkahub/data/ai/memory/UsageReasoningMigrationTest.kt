package me.rerere.rikkahub.data.ai.memory

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.migrations.Migration_42_43
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 42 → 43 给用量流水补推理 Token 列。
 *
 * 旧流水没有拆分信息，只能记 0；已有行必须原样保留，不能因为统计口径变化丢数据。
 */
@RunWith(AndroidJUnit4::class)
class UsageReasoningMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        RequerySQLiteOpenHelperFactory(),
    )

    @Test
    fun addsReasoningColumnAndKeepsExistingRows() {
        val name = "usage-record-v42"
        helper.createDatabase(name, 42).use { db ->
            db.execSQL(
                "INSERT INTO usage_record (created_at, source, provider_id, model_id, model_name, " +
                    "assistant_id, conversation_id, prompt_tokens, completion_tokens, cached_tokens, " +
                    "cache_write_tokens) VALUES (1000, 'CHAT', 'provider', 'model', 'display', " +
                    "'assistant', 'conversation', 1200, 300, 800, 150)",
            )
        }
        helper.runMigrationsAndValidate(name, 43, true, Migration_42_43).use { db ->
            db.query(
                "SELECT prompt_tokens, completion_tokens, cached_tokens, cache_write_tokens, reasoning_tokens " +
                    "FROM usage_record",
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1200, cursor.getInt(0))
                assertEquals(300, cursor.getInt(1))
                assertEquals(800, cursor.getInt(2))
                assertEquals(150, cursor.getInt(3))
                assertEquals("旧流水没有推理拆分，只能记 0", 0, cursor.getInt(4))
                assertEquals(1, cursor.count)
            }
        }
    }
}
