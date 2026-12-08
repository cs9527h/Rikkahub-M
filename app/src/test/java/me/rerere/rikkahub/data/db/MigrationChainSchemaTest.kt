package me.rerere.rikkahub.data.db

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 迁移版本链的静态门禁（JVM 单测，不打开 SQLite）：
 *
 * 1. Room 导出的 schema 1..LATEST 必须连续存在，每个 schema 内记录的版本号必须与文件名一致；
 * 2. [AppDatabase] 的 AutoMigration 与 [AppDatabaseFactory] 注册的手动迁移必须拼出 1→2→…→LATEST
 *    每一步都有归属，缺一环就在这里红，而不是等到老用户升级时 Room 抛 IllegalStateException。
 *
 * 真正的事务级升级校验由 androidTest 的 FullMigrationMatrixTest 在设备/模拟器上逐版本打开生产库
 * 完成；本测试只保证版本链与注册表本身不断裂。
 */
class MigrationChainSchemaTest {

    private val appModuleDir: File by lazy {
        val candidates = listOf(
            File("."),
            File("app"),
            File(".."),
        )
        candidates.firstNotNullOfOrNull { root ->
            File(root, "schemas/me.rerere.rikkahub.data.db.AppDatabase").takeIf { it.isDirectory }
                ?: File(root, "app/schemas/me.rerere.rikkahub.data.db.AppDatabase").takeIf { it.isDirectory }
        } ?: error("找不到 Room schema 目录（测试工作目录：${File(".").absolutePath}）")
    }

    private val schemaDir: File =
        File(appModuleDir, "schemas/me.rerere.rikkahub.data.db.AppDatabase")

    private val sourceRoot: File by lazy {
        // app/src/main/java 相对 app 模块目录
        File(appModuleDir, "src/main/java/me/rerere/rikkahub/data/db")
    }

    @Test fun `schemas exist consecutively from 1 to latest and record matching versions`() {
        val schemaFiles = schemaDir.listFiles { it -> it.extension == "json" }
            ?.map { it.nameWithoutExtension.toIntOrNull() ?: -1 }
            ?.filter { it > 0 }
            ?.sorted()
            .orEmpty()
        assertTrue("schema 目录为空：${schemaDir.absolutePath}", schemaFiles.isNotEmpty())
        assertEquals((1..schemaFiles.last()).toList(), schemaFiles)

        val json = Json { ignoreUnknownKeys = true }
        schemaFiles.forEach { version ->
            val element = json.parseToJsonElement(File(schemaDir, "$version.json").readText()).jsonObject
            val recorded = element["database"]?.jsonObject?.get("version")?.jsonPrimitive?.intOrNull
            assertEquals("schema $version.json 记录的版本号不一致", version, recorded)
        }
    }

    @Test fun `every adjacent migration step 1 to latest is registered as auto or manual`() {
        val latest = schemaDir.listFiles { it -> it.extension == "json" }!!
            .maxOf { it.nameWithoutExtension.toInt() }

        val appDatabaseSource = File(sourceRoot, "AppDatabase.kt").readText()
        val factorySource = File(sourceRoot, "AppDatabaseFactory.kt").readText()

        val registered = mutableSetOf<Pair<Int, Int>>()
        Regex("AutoMigration\\(\\s*from\\s*=\\s*(\\d+)\\s*,\\s*to\\s*=\\s*(\\d+)")
            .findAll(appDatabaseSource)
            .forEach { registered += it.groupValues[1].toInt() to it.groupValues[2].toInt() }
        Regex("Migration_(\\d+)_(\\d+)")
            .findAll(factorySource)
            .forEach { registered += it.groupValues[1].toInt() to it.groupValues[2].toInt() }

        for (from in 1 until latest) {
            assertTrue(
                "缺少迁移步骤 $from→${from + 1}",
                registered.contains(from to from + 1),
            )
        }
        // 注册表里不允许出现指向最新版本之外或自环的迁移。
        registered.forEach { (from, to) ->
            assertTrue("迁移 $from→$to 越界", to in 2..latest && from in 1 until to)
        }
    }
}
