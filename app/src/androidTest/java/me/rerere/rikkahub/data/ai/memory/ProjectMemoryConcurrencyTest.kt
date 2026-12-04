package me.rerere.rikkahub.data.ai.memory

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.MemoryWriteResult
import me.rerere.rikkahub.data.repository.WorkspaceMemoryAccess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

/**
 * RM-039 并发写入、项目删除与异常顺序的真实 Room 用例。
 *
 * 不再只测独立函数：写锁、workspace 访问闸门和真实 DAO 一起跑。
 * - 并发创建 20 个文件不能丢行；
 * - 并发覆盖同一路径不能抛异常，最终只有一行；
 * - 项目删除与写入被闸门串行化：删除后新写入必须被拒绝，已存在内容不因删除丢失。
 */
@RunWith(AndroidJUnit4::class)
class ProjectMemoryConcurrencyTest {

    private fun database(): AppDatabase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .openHelperFactory(RequerySQLiteOpenHelperFactory())
            .build()
    }

    @Test
    fun concurrentProjectWritesDoNotLoseFilesOrThrow() = runBlocking {
        val db = database()
        try {
            val repo = MemoryRepository(db.memoryDao())
            val scope = MemoryScopes.projectScope(Uuid.random())
            val paths = (1..20).map { "/topics/concurrent-$it.md" }
            paths.map { path ->
                async {
                    repo.writeFile(
                        scope,
                        path,
                        "---\ntitle: 并发\n---\n\n- [stated] $path",
                        MemoryRepository.NEW_FILE_VERSION,
                    )
                }
            }.awaitAll().forEach { assertTrue(it is MemoryWriteResult.Success) }
            assertEquals(paths.size, repo.getFiles(scope).size)

            val samePath = "/topics/same-path.md"
            val samePathResults = (1..12).map { index ->
                async {
                    repo.writeFile(
                        scope,
                        samePath,
                        "---\ntitle: 并发\n---\n\n- [stated] 第 $index 次写入",
                        MemoryRepository.NEW_FILE_VERSION,
                    )
                }
            }.awaitAll()
            // NEW_FILE_VERSION 的契约是「只在还不存在时创建」：并发创建同一路径时只允许一个赢，
            // 其余按版本冲突拒绝（而不是后写覆盖先写）。关键是绝不能落成两行。
            assertEquals(
                "并发创建同一路径只能有一个成功：${samePathResults.map { it::class.simpleName }}",
                1,
                samePathResults.count { it is MemoryWriteResult.Success },
            )
            assertTrue(
                "其余必须是版本冲突，不能是静默成功或内部错误：${samePathResults.map { it::class.simpleName }}",
                samePathResults.filterNot { it is MemoryWriteResult.Success }.all { it is MemoryWriteResult.Conflict },
            )
            val final = repo.getFiles(scope).filter { it.path == samePath }
            assertEquals("同一路径只能有一行", 1, final.size)
        } finally {
            db.close()
        }
    }

    @Test
    fun projectDeletionAndWritesAreOrderedByTheSameGate() = runBlocking {
        val db = database()
        try {
            val repo = MemoryRepository(db.memoryDao())
            val workspace = Uuid.random()
            db.workspaceDao().upsert(
                WorkspaceEntity(
                    id = workspace.toString(),
                    name = "Concurrent project",
                    root = "root-$workspace",
                    createdAt = 1,
                    updatedAt = 1,
                )
            )
            val gate = WorkspaceMemoryAccess(db.workspaceDao())
            val scope = MemoryScopes.projectScope(workspace)

            // 先写入一条，证明项目删除不会清空已有记忆文件。
            repo.writeFile(scope, "/topics/before.md", "- [stated] 删除前", MemoryRepository.NEW_FILE_VERSION)

            val delete = async { gate.removeWorkspace(workspace.toString()) }
            val writeAfterDelete = async {
                delay(10)
                gate.whileLive(workspace.toString()) {
                    repo.writeFile(scope, "/topics/after.md", "- [stated] 删除后", MemoryRepository.NEW_FILE_VERSION)
                }
            }
            assertTrue(delete.await() != null)
            assertNull("删除后持有旧工具/旧调用的写入必须被拒绝", writeAfterDelete.await())
            assertTrue(repo.getFile(scope, "/topics/before.md") != null)
            assertNull(repo.getFile(scope, "/topics/after.md"))
        } finally {
            db.close()
        }
    }

    @Test
    fun projectMemorySurvivesDatabaseReopenAfterProcessDeath() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "rm039-recovery-${Uuid.random()}.db"
        val workspace = Uuid.random()
        val scope = MemoryScopes.projectScope(workspace)
        val assistantId = Uuid.random()
        val privateScope = assistantId.toString()
        fun open() = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .openHelperFactory(RequerySQLiteOpenHelperFactory())
            .build()

        var db = open()
        try {
            db.workspaceDao().upsert(
                WorkspaceEntity(
                    id = workspace.toString(),
                    name = "Recovered project",
                    root = "root-$workspace",
                    createdAt = 1,
                    updatedAt = 1,
                )
            )
            val repo = MemoryRepository(db.memoryDao())
            repo.writeFile(
                scope,
                "/topics/recovered.md",
                "- [stated] 进程重启后仍然有效的项目规则",
                MemoryRepository.NEW_FILE_VERSION,
            )
            // 同一路径在助手私有库放一条不同内容：重启后如果串库，就会读到这条。
            repo.writeFile(
                privateScope,
                "/topics/recovered.md",
                "- [stated] 助手私有库规则",
                MemoryRepository.NEW_FILE_VERSION,
            )
        } finally {
            // 模拟进程被杀：连接在这里关闭，内存中的 DAO/Repository 全部作废。
            db.close()
        }

        db = open()
        try {
            val repo = MemoryRepository(db.memoryDao())
            assertTrue("项目身份必须持久化", db.workspaceDao().getById(workspace.toString()) != null)
            val projectFile = repo.getFile(scope, "/topics/recovered.md")
            assertTrue(
                "重启后必须仍能按项目作用域召回原内容",
                projectFile?.content?.contains("进程重启后仍然有效的项目规则") == true,
            )
            assertTrue(
                "重启后不能串到同一路径的助手私有内容",
                projectFile?.content?.contains("助手私有库规则") == false,
            )
            assertTrue(
                "助手私有库本身仍只在自己的作用域",
                repo.getFile(privateScope, "/topics/recovered.md")?.content?.contains("助手私有库规则") == true,
            )
            assertEquals("重启后不能多出别的作用域文件", 1, repo.getFiles(scope).size)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun deletedProjectScopeIsStillInvisibleWithoutFallback() = runBlocking {
        val db = database()
        try {
            val repo = MemoryRepository(db.memoryDao())
            val workspace = Uuid.random()
            db.workspaceDao().upsert(
                WorkspaceEntity(
                    workspace.toString(),
                    "Deleted project",
                    "root-$workspace",
                    createdAt = 1,
                    updatedAt = 1
                )
            )
            val assistant = me.rerere.rikkahub.data.model.Assistant(
                id = Uuid.random(),
                workspaceId = workspace,
                enableMemory = true,
                writeToProjectMemory = true,
            )
            repo.writeFile(
                MemoryScopes.projectScope(workspace),
                "/topics/project.md",
                "- [stated] 项目专用规则",
                MemoryRepository.NEW_FILE_VERSION,
            )
            db.workspaceDao().deleteById(workspace.toString())
            val store = object : MemoryRecallStore {
                override suspend fun search(
                    scope: String,
                    query: String
                ) = repo.searchRecallWithDiagnostics(scope, query)
                override suspend fun file(scope: String, path: String) = repo.getFile(scope, path)
            }
            val request = buildRecallInjection(
                assistant = assistant,
                query = "项目专用规则",
                hasTools = false,
                store = store,
                projectAvailable = db.workspaceDao().getById(workspace.toString()) != null,
            )
            assertNull("项目删除后不注入，也不回退私有库", request)
        } finally {
            db.close()
        }
    }
}
