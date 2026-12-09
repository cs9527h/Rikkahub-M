package me.rerere.rikkahub.data.db.migrations

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 全量升级矩阵：从每一个历史版本 1..45 用**生产**的 [AppDatabaseFactory] 打开到最新版。
 *
 * 为什么不用 `helper.runMigrationsAndValidate` 手写迁移列表：生产路径里还有 Room 生成的
 * 十几条 AutoMigration，手写列表只能覆盖一部分，测出来的结论和用户实际升级不是一回事。
 * 这里先让 helper 按历史 schema 建库、写入真实形态的行，再交给生产工厂打开，
 * 由 Room 自己按注册表跑完所有手动 + 自动迁移，最后由 Room 校验表、列、索引、外键。
 *
 * 任一版本迁移失败都会累积到结尾一起报，避免"修一个跑一次 CI"。
 */
@RunWith(AndroidJUnit4::class)
class FullMigrationMatrixTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        RequerySQLiteOpenHelperFactory(),
    )

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    /** 数据库当前版本；新增迁移时必须一起抬高，矩阵与 schema 目录共用这个数字。 */
    private val LATEST_VERSION = 46

    /** 当前最新版本的全部业务表。升级结束后必须一个不少，否则说明有迁移把表删了。 */
    private val expectedTables = listOf(
        "ConversationEntity",
        "memory_file",
        "memory_recall",
        "history_memory_batch",
        "history_memory_candidate",
        "history_memory_job",
        "history_memory_task_log",
        "history_memory_seen",
        "memory_scope_state",
        "memory_bulk_undo",
        "memory_consolidation",
        "GenMediaEntity",
        "message_node",
        "managed_files",
        "favorites",
        "workspaces",
        "conversation_folder",
        "media_creation_session",
        "media_creation_node",
        "media_creation_record",
        "translation_history",
        "usage_record",
    )

    @Test
    fun everyHistoricalVersionMigratesToLatestWithoutLosingData() {
        val failures = mutableListOf<String>()

        for (start in 1..LATEST_VERSION) {
            val databaseName = "rm065-history-$start.db"
            context.deleteDatabase(databaseName)
            // 用该版本自己的 schema 建库，模拟"老用户装的是这一版"
            helper.createDatabase(databaseName, start).use { db ->
                // v1..v6 的会话表用 `messages` 存正文，v7 之后换成 `nodes`。按该版本真实 schema
                // 选列名：写死 `messages` 会让 v7+ 的插入报 "no column named messages"，
                // 矩阵用例变成假失败，看不出迁移本身有没有问题。
                val bodyColumn = if ("nodes" in db.columnNames("ConversationEntity")) "nodes" else "messages"
                db.execSQL(
                    "INSERT INTO ConversationEntity (id, title, $bodyColumn, create_at, update_at) " +
                        "VALUES ('conv-$start', 'title-$start', '[]', 1000, 2000)",
                )
            }

            val database = AppDatabaseFactory.create(context, databaseName)
            try {
                run {
                    val sqlite = database.openHelper.writableDatabase

                    val tables = mutableSetOf<String>()
                    sqlite.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { c ->
                        while (c.moveToNext()) tables += c.getString(0)
                    }
                    val missing = expectedTables.filterNot { it in tables }
                    assertTrue("v$start→$LATEST_VERSION 缺少表: $missing", missing.isEmpty())

                    sqlite.query(
                        "SELECT title FROM ConversationEntity WHERE id = 'conv-$start'",
                    ).use { c ->
                        assertTrue("v$start→$LATEST_VERSION 会话行丢失", c.moveToFirst())
                        assertEquals("title-$start", c.getString(0))
                    }

                    sqlite.query("PRAGMA integrity_check").use { c ->
                        assertTrue(c.moveToFirst())
                        assertEquals("v$start→$LATEST_VERSION integrity_check", "ok", c.getString(0))
                    }
                    sqlite.query("PRAGMA foreign_key_check").use { c ->
                        assertEquals("v$start→$LATEST_VERSION 外键出现悬空引用", 0, c.count)
                    }
                }
            } catch (t: Throwable) {
                failures += "v$start→$LATEST_VERSION: ${t.javaClass.simpleName}: ${t.message}"
            } finally {
                database.close()
                context.deleteDatabase(databaseName)
            }
        }

        assertTrue(
            "以下升级路径失败（共 ${failures.size}/$LATEST_VERSION）:\n" + failures.joinToString("\n"),
            failures.isEmpty(),
        )
    }

    /**
     * 用量流水是唯一在 v43 新增"推理 Token"的表。凡是升级后存在该表的起点，
     * 都要保证旧行照旧可读、新列有默认值 0，不能因为加了列把历史计费记录读挂。
     */
    @Test
    fun usageRecordKeepsRowsAndDefaultsReasoningTokenFromEveryVersionThatHasIt() {
        val failures = mutableListOf<String>()
        var checked = 0

        for (start in 1..LATEST_VERSION) {
            // Never let the target app or another matrix row open this fixture by its usual name.
            val databaseName = "rm065-usage-$start.db"
            context.deleteDatabase(databaseName)
            var hasUsageTable = false
            helper.createDatabase(databaseName, start).use { db ->
                if (start == 39) {
                    assertTrue(
                        "v39 fixture already has the v41 failureStage column before migration",
                        "failureStage" !in db.columnNames("history_memory_job"),
                    )
                }
                val tables = mutableSetOf<String>()
                db.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { c ->
                    while (c.moveToNext()) tables += c.getString(0)
                }
                hasUsageTable = "usage_record" in tables
                if (hasUsageTable) {
                    // usage_record 从 v31 起才有，且 cached_tokens 是 NOT NULL 且无默认值，
                    // 必须显式给值；cache_write_tokens / reasoning_tokens 有默认 0，留给迁移补。
                    db.execSQL(
                        "INSERT INTO usage_record (created_at, source, provider_id, model_id, model_name, " +
                            "assistant_id, conversation_id, prompt_tokens, completion_tokens, cached_tokens) " +
                            "VALUES (1000, 'CHAT', 'p', 'm', 'n', 'a', 'c', 10, 20, 0)",
                    )
                }
            }

            if (hasUsageTable) {
                checked++
                val database = AppDatabaseFactory.create(context, databaseName)
                try {
                    run {
                        database.openHelper.writableDatabase.query(
                            "SELECT prompt_tokens, completion_tokens, reasoning_tokens FROM usage_record",
                        ).use { c ->
                            assertTrue("v$start 用量行丢失", c.moveToFirst())
                            assertEquals(10, c.getInt(0))
                            assertEquals(20, c.getInt(1))
                            assertEquals("v$start→$LATEST_VERSION 推理 Token 默认值应为 0", 0, c.getInt(2))
                            assertEquals(1, c.count)
                        }
                    }
                } catch (t: Throwable) {
                    failures += "v$start→$LATEST_VERSION: ${t.message}"
                } finally {
                    database.close()
                    context.deleteDatabase(databaseName)
                }
            } else {
                context.deleteDatabase(databaseName)
            }
        }

        assertTrue("没有找到任何带 usage_record 的历史版本，用例本身失效", checked > 0)
        assertTrue("用量流水升级失败:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    /** 该版本 schema 里某张表实际有哪些列；老库不能按当前列名插入。 */
    private fun SupportSQLiteDatabase.columnNames(table: String): Set<String> {
        val columns = mutableSetOf<String>()
        query("PRAGMA table_info($table)").use { cursor ->
            while (cursor.moveToNext()) columns += cursor.getString(1)
        }
        return columns
    }
}
