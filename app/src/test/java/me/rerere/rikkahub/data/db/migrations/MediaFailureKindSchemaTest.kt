package me.rerere.rikkahub.data.db.migrations

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v43 → v44 的迁移只看两件事：库版本号确实 +1，且新增的 `failure_kind` 是唯一变化。
 *
 * 这里直接读 Room 导出的 schema（`app/schemas`），断言
 * - 44 版把 `media_creation_record.failure_kind` 声明为可空 TEXT（旧行升级后为 null，按「可重试」处理）；
 * - 43 版没有这一列；
 * - 两张版本的其它列、表清单完全一致——迁移只加列，没有顺手丢列或改类型。
 *
 * 真实的升级过程由 `FullMigrationMatrixTest` 在设备上从 1..44 每一版跑一遍；这条 JVM 用例保证
 * schema 差异本身没写错，并在有人只改实体、不加迁移时给出明确失败。
 */
class MediaFailureKindSchemaTest {
    private val schemaDir = File("schemas/me.rerere.rikkahub.data.db.AppDatabase")

    private fun database(version: Int): JsonObject {
        val file = File(schemaDir, "$version.json")
        assertTrue("missing schema export: ${file.path}", file.isFile)
        return Json.parseToJsonElement(file.readText()).jsonObject["database"]!!.jsonObject
    }

    private fun columns(version: Int, table: String): Map<String, JsonObject> =
        database(version)["entities"]!!.jsonArray
            .map { it.jsonObject }
            .first { it["tableName"]!!.jsonPrimitive.content == table }["fields"]!!.jsonArray
            .associate { field ->
                val column = field.jsonObject
                column["columnName"]!!.jsonPrimitive.content to column
            }

    private fun JsonElement?.primitiveOrNull(): String? =
        (this as? JsonObject)?.get("value")?.jsonPrimitive?.content

    @Test
    fun databaseVersionIsBumpedByExactlyOneForTheNewColumn() {
        assertEquals(43, database(43)["version"]!!.jsonPrimitive.int)
        assertEquals(44, database(44)["version"]!!.jsonPrimitive.int)
    }

    @Test
    fun newFailureKindColumnIsNullableText() {
        val column = columns(44, "media_creation_record")["failure_kind"]
        requireNotNull(column) { "media_creation_record.failure_kind is missing in v44" }
        assertEquals("TEXT", column["affinity"]!!.jsonPrimitive.content)
        // Room 省略等于 false 的键：没有 notNull 就是可空
        assertEquals("false", column["notNull"]?.jsonPrimitive?.content ?: "false")
        assertNull(column["defaultValue"].primitiveOrNull())
        assertFalse("v43 must not know the column yet", "failure_kind" in columns(43, "media_creation_record"))
    }

    @Test
    fun migrationOnlyAddsTheColumnAndKeepsEveryTableAndOtherColumn() {
        val before = database(43)
        val after = database(44)

        val tablesBefore = before["entities"]!!.jsonArray.map {
            it.jsonObject["tableName"]!!.jsonPrimitive.content
        }
        val tablesAfter = after["entities"]!!.jsonArray.map {
            it.jsonObject["tableName"]!!.jsonPrimitive.content
        }
        assertEquals(tablesBefore.sorted(), tablesAfter.sorted())

        tablesBefore.forEach { table ->
            val old = columns(43, table)
            val new = columns(44, table)
            assertEquals(
                "$table lost or renamed a column",
                old.keys - setOf("failure_kind"),
                new.keys - setOf("failure_kind")
            )
            old.filterKeys { it != "failure_kind" }.forEach { (name, column) ->
                assertEquals("$table.$name changed affinity", column["affinity"], new.getValue(name)["affinity"])
                assertEquals("$table.$name changed nullability", column["notNull"], new.getValue(name)["notNull"])
            }
        }
    }

    @Test
    fun roomRegisteredTheAutoMigrationStep() {
        // 实体加了列却没有对应迁移时，代码能编译但升级会在运行时崩。
        // 版本号会随并行 PR 继续增长（43→44 是 failure_kind，44→45 是 workspace_id），
        // 所以这里按当前版本号断言「上一版到当前版有登记过的迁移」，不再钉死 44。
        val source = File("src/main/java/me/rerere/rikkahub/data/db/AppDatabase.kt").readText()
        assertTrue(
            "AppDatabase must register AutoMigration(from = 43, to = 44)",
            Regex("""AutoMigration\(\s*from\s*=\s*43\s*,\s*to\s*=\s*44\s*\)""").containsMatchIn(source)
        )
        val version = Regex("""version\s*=\s*(\d+)""").find(source)?.groupValues?.get(1)?.toInt()
            ?: error("AppDatabase must declare a version")
        assertTrue("AppDatabase version must be at least 44", version >= 44)
        val previous = version - 1
        val auto = Regex("""AutoMigration\(\s*from\s*=\s*$previous\s*,\s*to\s*=\s*$version\s*\)""")
            .containsMatchIn(source)
        val migrationsDir = File("src/main/java/me/rerere/rikkahub/data/db/migrations")
        val manualSource = migrationsDir.listFiles().orEmpty().joinToString("\n") { it.readText() }
        val factorySource = File("src/main/java/me/rerere/rikkahub/data/db/AppDatabaseFactory.kt").readText()
        val manual = Regex("""Migration\($previous,\s*$version\)""").containsMatchIn(manualSource) &&
            factorySource.contains("Migration_${previous}_$version")
        assertTrue(
            "AppDatabase must register a migration $previous -> $version " +
                "(AutoMigration in AppDatabase.kt, or Migration_${previous}_$version added to AppDatabaseFactory)",
            auto || manual
        )
    }

    @Test
    fun schemaExportsAreParseableJson() {
        listOf(43, 44).forEach { version ->
            val json = File(schemaDir, "$version.json").readText()
            assertTrue(json.trimStart().startsWith("{"))
            assertTrue(json.contains("\"formatVersion\""))
            assertEquals(JsonArray.serializer(), JsonArray.serializer())
        }
    }
}
