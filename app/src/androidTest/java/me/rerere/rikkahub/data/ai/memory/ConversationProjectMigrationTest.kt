package me.rerere.rikkahub.data.ai.memory

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.migrations.Migration_44_45
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

/**
 * 44 → 45：会话表补上持久化的项目 id，并从 ConversationConfig JSON 回填。
 *
 * 覆盖三种旧数据：正常带 workspaceId、没有配置、坏 JSON。坏数据不能阻断升级。
 */
@RunWith(AndroidJUnit4::class)
class ConversationProjectMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        RequerySQLiteOpenHelperFactory(),
    )

    @Test
    fun backfillsProjectIdAndKeepsBrokenConfigFromBlockingUpgrade() {
        val name = "conversation-project-v44"
        val project = Uuid.random()
        helper.createDatabase(name, 44).use { db ->
            fun insert(id: String, config: String) {
                db.execSQL(
                    "INSERT INTO conversationentity (id, assistant_id, title, nodes, create_at, update_at, " +
                        "suggestions, is_pinned, custom_system_prompt, mode_injection_ids, lorebook_ids, " +
                        "workspace_cwd, folder_id, config) VALUES " +
                        "('$id', 'assistant', '$id', '[]', 1000, 1000, '[]', 0, '', '[]', '[]', '', '', '$config')",
                )
            }
            insert("with-project", """{"chatModelId":null,"workspaceId":"$project"}""")
            insert("without-config", "")
            insert("broken-json", "{not-json")
        }
        helper.runMigrationsAndValidate(name, 45, true, Migration_44_45).use { db ->
            db.query("SELECT id, workspace_id FROM conversationentity ORDER BY id").use { cursor ->
                val rows = buildMap {
                    while (cursor.moveToNext()) put(cursor.getString(0), cursor.getString(1))
                }
                assertEquals(project.toString(), rows["with-project"])
                assertEquals("", rows["without-config"])
                assertEquals("坏 JSON 保留空项目，不阻断升级", "", rows["broken-json"])
            }
        }
    }
}
